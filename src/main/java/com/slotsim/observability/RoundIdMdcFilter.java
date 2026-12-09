package com.slotsim.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** For requests about an existing round (replay, reconciliation), put its id in the MDC from the first log line. */
@Component
public class RoundIdMdcFilter extends OncePerRequestFilter {

    private static final Pattern ROUND_IN_PATH = Pattern.compile(
            "/(?:rounds|admin/reconciliation)/([0-9a-fA-F-]{36})(?:/.*)?");

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Matcher m = ROUND_IN_PATH.matcher(request.getRequestURI());
        boolean set = m.matches();
        if (set) {
            MDC.put("roundId", m.group(1));
        }
        try {
            chain.doFilter(request, response);
        } finally {
            if (set) {
                MDC.remove("roundId");
            }
        }
    }
}
