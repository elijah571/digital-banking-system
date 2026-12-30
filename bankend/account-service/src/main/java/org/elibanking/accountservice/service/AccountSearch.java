package org.elibanking.accountservice.service;

import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.elibanking.accountservice.entity.Account;
import org.elibanking.accountservice.entity.AccountStatus;
import org.elibanking.accountservice.repository.AccountRepository;
import org.elibanking.common.web.SearchText;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/** The search of the staff list. The database searches, so it finds every account and not only the newest ones. */
@Service
@RequiredArgsConstructor
public class AccountSearch {

    public static final int MOST = 100;

    /** The id decides between equal rows, so no row is on two pages. */
    public enum Order {
        NEWEST(Sort.by(Sort.Direction.DESC, "createdAt", "id")),
        OLDEST(Sort.by(Sort.Direction.ASC, "createdAt", "id")),
        NAME(Sort.by("accountHolderName", "id")),
        HIGHEST(Sort.by(Sort.Direction.DESC, "balance", "id")),
        LOWEST(Sort.by("balance", "id"));

        private final Sort sort;

        Order(Sort sort) {
            this.sort = sort;
        }
    }

    /**
     * @param contacts whether the search also looks in emails and phone numbers. The public demo hides those from its shared logins,
     *                 and a search that looks there would give them away one letter at a time.
     * @param owners   only the accounts of these users, for the page that lists users
     */
    public record Wanted(String text, boolean contacts, AccountStatus status, List<String> owners) {
    }

    private final AccountRepository accounts;

    @Transactional(readOnly = true)
    public Page<Account> find(Wanted wanted, Order order, int page, int size) {
        String text = SearchText.contains(wanted.text());
        List<String> fields = wanted.contacts() ? List.of("accountNumber", "accountHolderName", "email", "phone")
                : List.of("accountNumber", "accountHolderName");
        return accounts.findAll((row, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            if (text != null) {
                all.add(cb.or(fields.stream().map(field -> cb.like(cb.lower(row.get(field)), text, SearchText.ESCAPE)).toArray(Predicate[]::new)));
            }
            if (wanted.status() != null) all.add(cb.equal(row.get("accountStatus"), wanted.status()));
            if (wanted.owners() != null) all.add(row.get("ownerId").in(wanted.owners()));
            return cb.and(all.toArray(Predicate[]::new));
        }, PageRequest.of(Math.max(0, page), Math.clamp(size, 1, MOST), order.sort));
    }
}
