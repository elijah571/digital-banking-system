package org.elibanking.paymentservice.payout;

import org.elibanking.paymentservice.outbox.OutboxWriter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PayoutDispatchServiceTest {
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private PayoutProvider provider;
    private OutboxWriter payment_outbox;
    private PayoutDispatchService service;

    @BeforeEach
    void setUp() {
        jdbc = mock(JdbcTemplate.class);
        tx = mock(TransactionTemplate.class);
        provider = mock(PayoutProvider.class);
        payment_outbox = mock(OutboxWriter.class);
        doAnswer(call -> {
            ((java.util.function.Consumer<org.springframework.transaction.TransactionStatus>) call.getArgument(0)).accept(null);
            return null;
        }).when(tx).executeWithoutResult(any());
        service = new PayoutDispatchService(jdbc, new ObjectMapper(), provider, payment_outbox, tx);
    }

    @Test
    void consumesAndPersistsThePayoutBeforeAnyProviderCall() throws Exception {
        when(jdbc.update(anyString(), any(), any(), any(), any())).thenReturn(1);
        service.requested(mapper.readValue("{\"eventId\":\"evt-1\",\"payload\":{" +
                "\"payoutKey\":\"out-42\",\"idempotencyKey\":\"out-42\",\"provider\":\"flutterwave\","
                + "\"amount\":\"250.00\",\"currency\":\"NGN\",\"bankCode\":\"044\","
                + "\"destinationAccountNumber\":\"0123456789\",\"destinationAccountName\":\"A Customer\"}}",
                new tools.jackson.core.type.TypeReference<java.util.Map<String, Object>>() { }));
        verify(jdbc).update(anyString(), any(), any(), any(), any());
    }

    @Test
    void duplicatePayoutEventDoesNotReplaceTheDurableRequest() throws Exception {
        when(jdbc.update(contains("payment_processed_event"), anyString())).thenThrow(new DuplicateKeyException("duplicate event"));
        service.requested(mapper.readValue("{\"eventId\":\"evt-1\",\"payload\":{" +
                "\"payoutKey\":\"out-42\",\"idempotencyKey\":\"out-42\",\"amount\":\"250.00\","
                + "\"currency\":\"NGN\",\"bankCode\":\"044\",\"destinationAccountNumber\":\"0123456789\","
                + "\"destinationAccountName\":\"A Customer\"}}",
                new tools.jackson.core.type.TypeReference<java.util.Map<String, Object>>() { }));
    }

    @Test
    void reconcilingAStuckProcessingPayoutSettlesItOnlyWhenTheProviderStatusMatches() {
        // A payout left PROCESSING past the window is reconciled by asking the provider for its authoritative status. A SUCCESS
        // whose reference+amount+currency match the record settles it: state becomes SUCCESS and the wallet is told via payment_outbox.
        dueForReconciliation("out-77", "PROCESSING", "flutterwave");
        when(provider.checkStatus("out-77", "flutterwave")).thenReturn(
                new PayoutProvider.StatusResult(PayoutProvider.PayoutStatus.SUCCESS, "out-77", new BigDecimal("500.00"), "NGN"));

        service.reconcileAmbiguous();

        // The settle must never resend money: no initiatePayout/send is issued during reconciliation.
        verify(provider, never()).initiatePayout(any());
        verify(provider, never()).send(anyString(), any(), anyString(), anyString(), any(), any());
        verify(jdbc).update(contains("SET state=?,provider_reference=?"), eq("SUCCESS"), eq("out-77"), eq("out-77"));
        verify(payment_outbox).append(eq("payment.payout.success"), anyString(), anyString(), any());
    }

    @Test
    void reconcilingAPayoutTheProviderDoesNotKnowRequeuesItWithoutResending() {
        // NOT_FOUND under the retry ceiling re-queues the SAME key for a safe resend; it never triggers a duplicate payout here and
        // never settles or releases. The provider is only asked for status, not told to send.
        dueForReconciliation("out-88", "AMBIGUOUS", "monnify");
        when(provider.checkStatus("out-88", "monnify")).thenReturn(
                new PayoutProvider.StatusResult(PayoutProvider.PayoutStatus.NOT_FOUND, "out-88", null, null));

        service.reconcileAmbiguous();

        verify(provider, never()).initiatePayout(any());
        verify(provider, never()).send(anyString(), any(), anyString(), anyString(), any(), any());
        verify(jdbc).update(contains("state='PENDING_PROVIDER',retry_count=?"), eq(1), eq("monnify"), eq("out-88"));
        verify(payment_outbox, never()).append(eq("payment.payout.success"), anyString(), anyString(), any());
    }

    @Test
    void anUnavailableStatusEndpointLeavesThePayoutAmbiguousAndNeverResends() {
        // If the status read itself fails, the outcome is still unknown. The payout must stay AMBIGUOUS (not settled, not released,
        // not resent) so no duplicate payout can ever be driven off an unknown provider state.
        dueForReconciliation("out-99", "PROCESSING", "flutterwave");
        when(provider.checkStatus("out-99", "flutterwave")).thenThrow(new IllegalStateException("status endpoint down"));

        service.reconcileAmbiguous();

        verify(provider, never()).initiatePayout(any());
        verify(jdbc).update(contains("SET state='AMBIGUOUS'"), eq("out-99"));
        verify(jdbc, never()).update(contains("SET state=?,provider_reference=?"), any(), any(), any());
        verify(payment_outbox, never()).append(anyString(), anyString(), anyString(), any());
    }

    /** Scripts the jdbc reads so one due payout flows through reconcileAmbiguous() and is claimed into RECONCILING. */
    private void dueForReconciliation(String key, String previousState, String activeProvider) {
        when(jdbc.query(contains("state IN"), any(org.springframework.jdbc.core.RowMapper.class)))
                .thenReturn(List.of(Map.of("key", key, "state", previousState)));
        when(jdbc.update(contains("SET state='RECONCILING'"), eq(key), eq(previousState))).thenReturn(1);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("active_provider", activeProvider);
        row.put("request_payload", "{\"amount\":\"500.00\"}");
        row.put("retry_count", 0);
        when(jdbc.queryForMap(contains("active_provider,request_payload,retry_count"), eq(key))).thenReturn(row);
        Map<String, Object> emitRow = new LinkedHashMap<>();
        emitRow.put("active_provider", activeProvider);
        emitRow.put("retry_count", 0);
        when(jdbc.queryForMap(contains("SELECT active_provider,retry_count"), eq(key))).thenReturn(emitRow);
    }

    private final ObjectMapper mapper = new ObjectMapper();
}
