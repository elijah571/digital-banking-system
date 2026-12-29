package org.elibanking.notificationservice.notice;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** The bell of the website and the app. A person sees and changes only their own notices: the user id comes from the signed token. */
@RestController
@RequestMapping("/api/v1/notifications")
public class NoticeController {

    public record Notices(int unread, List<NoticeStore.Saved> items) {
    }

    private final NoticeStore store;

    public NoticeController(NoticeStore store) {
        this.store = store;
    }

    @GetMapping
    public Notices list(@AuthenticationPrincipal Jwt user, @RequestParam(defaultValue = "50") int limit) {
        return new Notices(store.unread(user.getSubject()), store.newest(user.getSubject(), limit));
    }

    @PostMapping("/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void read(@AuthenticationPrincipal Jwt user, @RequestParam long upTo) {
        store.markRead(user.getSubject(), upTo);
    }

    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void readOne(@AuthenticationPrincipal Jwt user, @PathVariable long id) {
        store.markOneRead(user.getSubject(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal Jwt user, @PathVariable long id) {
        store.delete(user.getSubject(), id);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteAll(@AuthenticationPrincipal Jwt user, @RequestParam long upTo) {
        store.deleteAll(user.getSubject(), upTo);
    }
}
