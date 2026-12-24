package org.elibanking.paymentservice.payout;

import lombok.extern.slf4j.Slf4j;
import org.springframework.web.client.HttpStatusCodeException;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Logs why a provider refused a payout, so staff can see what to fix. Account numbers in the provider's words are hidden. */
@Slf4j
final class ProviderRefusal {

    private static final Pattern MESSAGE = Pattern.compile("\"(?:message|responseMessage)\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
    private static final int MAX_LENGTH = 200;

    private ProviderRefusal() {
    }

    static void log(String provider, String reference, HttpStatusCodeException refusal) {
        log.warn("{} refused payout {}: HTTP {}, {}", provider, reference, refusal.getStatusCode().value(),
                reason(refusal.getResponseBodyAsString()));
    }

    static String reason(String body) {
        Matcher found = MESSAGE.matcher(body == null ? "" : body);
        if (!found.find()) {
            return "no reason given";
        }
        String text = found.group(1).replaceAll("\\d{6,}", "******").replaceAll("[\\r\\n]|\\\\[rn]", " ").trim();
        return text.length() <= MAX_LENGTH ? text : text.substring(0, MAX_LENGTH);
    }
}
