package org.elibanking.authservice.service;

import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.elibanking.authservice.dto.UserResponse;
import org.elibanking.authservice.entity.Role;
import org.elibanking.authservice.repository.UserRepository;
import org.elibanking.common.web.SearchText;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;

/** The search of the page that lists users. */
@Service
@RequiredArgsConstructor
public class UserSearch {

    public static final int MOST = 100;

    /** The id decides between equal rows, so no row is on two pages. */
    public enum Order {
        NEWEST(Sort.by(Sort.Direction.DESC, "createdAt", "id")),
        OLDEST(Sort.by(Sort.Direction.ASC, "createdAt", "id")),
        NAME(Sort.by("fullName", "id"));

        private final Sort sort;

        Order(Sort sort) {
            this.sort = sort;
        }
    }

    /**
     * @param contacts whether the search also looks in emails. The public demo hides those from its shared logins, and a search that
     *                 looks there would give them away one letter at a time.
     * @param enabled  null for everybody
     */
    public record Wanted(String text, boolean contacts, Boolean enabled, boolean includeStaff) {
    }

    private final UserRepository users;

    @Transactional(readOnly = true)
    public Page<UserResponse> find(Wanted wanted, Order order, int page, int size) {
        String text = SearchText.contains(wanted.text());
        List<String> fields = wanted.contacts() ? List.of("fullName", "email") : List.of("fullName");
        return users.findAll((row, query, cb) -> {
            List<Predicate> all = new ArrayList<>();
            if (text != null) {
                all.add(cb.or(fields.stream().map(field -> cb.like(cb.lower(row.get(field)), text, SearchText.ESCAPE)).toArray(Predicate[]::new)));
            }
            if (wanted.enabled() != null) all.add(cb.equal(row.get("enabled"), wanted.enabled()));
            if (!wanted.includeStaff()) all.add(cb.equal(row.get("role"), Role.USER));
            return cb.and(all.toArray(Predicate[]::new));
        }, PageRequest.of(Math.max(0, page), Math.clamp(size, 1, MOST), order.sort)).map(UserResponse::from);
    }
}
