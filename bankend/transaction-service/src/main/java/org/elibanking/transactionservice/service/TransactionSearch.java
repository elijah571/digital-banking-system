package org.elibanking.transactionservice.service;

import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.elibanking.common.web.SearchText;
import org.elibanking.transactionservice.entity.Transaction;
import org.elibanking.transactionservice.entity.TransactionStatus;
import org.elibanking.transactionservice.repository.TransactionRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/** The search of the staff list. The database searches, so it finds every transfer and not only the newest ones. */
@Service
@RequiredArgsConstructor
public class TransactionSearch {

    public static final int MOST = 100;

    /** The id decides between equal rows, so no row is on two pages. */
    public enum Order {
        NEWEST(Sort.by(Sort.Direction.DESC, "createdAt", "id")),
        OLDEST(Sort.by(Sort.Direction.ASC, "createdAt", "id")),
        HIGHEST(Sort.by(Sort.Direction.DESC, "amount", "createdAt", "id")),
        LOWEST(Sort.by(Sort.Order.asc("amount"), Sort.Order.desc("createdAt"), Sort.Order.desc("id")));

        private final Sort sort;

        Order(Sort sort) {
            this.sort = sort;
        }
    }

    private final TransactionRepository transactions;

    @Transactional(readOnly = true)
    public Page<Transaction> find(String text, List<TransactionStatus> statuses, Order order, int page, int size) {
        String wanted = SearchText.contains(text);
        return transactions.findAll((row, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            if (wanted != null) {
                all.add(cb.or(Stream.of("id", "referenceNumber", "senderAccountNumber", "receiverAccountNumber", "description")
                        .map(field -> cb.like(cb.lower(row.get(field)), wanted, SearchText.ESCAPE)).toArray(Predicate[]::new)));
            }
            if (statuses != null && !statuses.isEmpty()) all.add(row.get("status").in(statuses));
            return cb.and(all.toArray(Predicate[]::new));
        }, PageRequest.of(Math.max(0, page), Math.clamp(size, 1, MOST), order.sort));
    }
}
