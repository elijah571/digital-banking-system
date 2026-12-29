package org.elibanking.accountservice.verification;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * One application is up to 19 MB, and it is in memory a few times while it is checked and locked. So its size is checked before it is
 * read, and they are handled one after the other. Without this, a few uploads together stop the whole service.
 */
@Component
public class PapersUploadFilter extends OncePerRequestFilter {

    static final long MAX_BYTES = 19_000_000;
    private final Semaphore place = new Semaphore(1, true);

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equals(request.getMethod()) || !(request.getRequestURI().endsWith("/verification/identity") || request.getRequestURI().endsWith("/verification/upgrade"));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
        long size = request.getContentLengthLong();
        if (size < 0) {
            refuse(response, HttpStatus.LENGTH_REQUIRED, "The size of the application is missing");
        } else if (size > MAX_BYTES) {
            refuse(response, HttpStatus.CONTENT_TOO_LARGE, "The picture or the video is too large. Please use a smaller picture, and record the video again.");
        } else if (!haveTurn()) {
            response.setHeader("Retry-After", "10");
            refuse(response, HttpStatus.SERVICE_UNAVAILABLE, "Many people send papers right now. Please try again in a few seconds.");
        } else {
            try {
                chain.doFilter(request, response);
            } finally {
                place.release();
            }
        }
    }

    /** The others wait a short time for their turn. Their files stay with the sender until then. */
    private boolean haveTurn() {
        try {
            return place.tryAcquire(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void refuse(HttpServletResponse response, HttpStatus status, String why) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.getWriter().write("{\"title\":\"" + status.getReasonPhrase() + "\",\"status\":" + status.value() + ",\"detail\":\"" + why + "\"}");
    }
}
