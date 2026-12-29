package org.elibanking.notificationservice.support;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.elibanking.notificationservice.support.SupportDesk.Category;
import org.elibanking.notificationservice.support.SupportDesk.Conversation;
import org.elibanking.notificationservice.support.SupportDesk.Person;
import org.elibanking.notificationservice.support.SupportDesk.Status;
import org.elibanking.notificationservice.support.SupportDesk.Ticket;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Support tickets for customers, and under {@code /admin} for the staff. SecurityConfig checks the rights of the staff. */
@RestController
@RequestMapping("/api/v1/support")
public class SupportController {

    public record NewTicket(@NotNull Category category, @NotBlank @Size(max = 120) String subject, @NotBlank @Size(max = 4000) String message) {
    }

    public record NewMessage(@NotBlank @Size(max = 4000) String message) {
    }

    private final SupportDesk desk;

    public SupportController(SupportDesk desk) {
        this.desk = desk;
    }

    @GetMapping("/tickets")
    public List<Ticket> mine(@AuthenticationPrincipal Jwt login) {
        return desk.ofCustomer(person(login));
    }

    @PostMapping("/tickets")
    @ResponseStatus(HttpStatus.CREATED)
    public Conversation open(@AuthenticationPrincipal Jwt login, @Valid @RequestBody NewTicket body) {
        return desk.open(person(login), body.category(), body.subject(), body.message());
    }

    @GetMapping("/tickets/{id}")
    public Conversation read(@AuthenticationPrincipal Jwt login, @PathVariable long id) {
        return desk.readAsCustomer(person(login), id);
    }

    @PostMapping("/tickets/{id}/messages")
    public Conversation write(@AuthenticationPrincipal Jwt login, @PathVariable long id, @Valid @RequestBody NewMessage body) {
        return desk.writeAsCustomer(person(login), id, body.message());
    }

    @PostMapping("/tickets/{id}/close")
    public Conversation close(@AuthenticationPrincipal Jwt login, @PathVariable long id) {
        return desk.closeAsCustomer(person(login), id);
    }

    @GetMapping("/admin/tickets")
    public List<Ticket> forStaff(@AuthenticationPrincipal Jwt login, @RequestParam(defaultValue = "WAITING") Status status) {
        return desk.forStaff(person(login), status);
    }

    @GetMapping("/admin/tickets/{id}")
    public Conversation readAsStaff(@AuthenticationPrincipal Jwt login, @PathVariable long id) {
        return desk.readAsStaff(person(login), id);
    }

    @PostMapping("/admin/tickets/{id}/messages")
    public Conversation answer(@AuthenticationPrincipal Jwt login, @PathVariable long id, @Valid @RequestBody NewMessage body) {
        return desk.answer(person(login), id, body.message());
    }

    @PostMapping("/admin/tickets/{id}/take")
    public Conversation take(@AuthenticationPrincipal Jwt login, @PathVariable long id) {
        return desk.take(person(login), id);
    }

    @PostMapping("/admin/tickets/{id}/close")
    public Conversation closeAsStaff(@AuthenticationPrincipal Jwt login, @PathVariable long id) {
        return desk.closeAsStaff(person(login), id);
    }

    /** The super admins of the demo have the same email domain as the public logins, but only the owner has their passwords. */
    private Person person(Jwt login) {
        String email = login.getClaimAsString("email");
        String name = login.getClaimAsString("name");
        List<String> roles = login.getClaimAsStringList("roles");
        boolean superAdmin = roles != null && roles.contains("ROLE_SUPER_ADMIN");
        return new Person(login.getSubject(), name == null || name.isBlank() ? "Customer" : name, email == null ? "" : email,
                !superAdmin && desk.isShared(email));
    }
}
