package com.slotsim.round;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.stereotype.Component;

/** Builds RFC 7807 problem responses as stored, replayable RoundResults. */
@Component
public class RoundProblems {

    private final ObjectMapper json;

    public RoundProblems(ObjectMapper json) {
        this.json = json;
    }

    public RoundResult problem(HttpStatus status, String type, String title, String detail, Map<String, Object> extra) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create("https://slotsim.example/problems/" + type));
        problem.setTitle(title);
        extra.forEach(problem::setProperty);
        return new RoundResult(status.value(), MediaType.APPLICATION_PROBLEM_JSON_VALUE, write(problem), false);
    }

    public RoundResult ok(HttpStatus status, Object body) {
        return new RoundResult(status.value(), MediaType.APPLICATION_JSON_VALUE, write(body), false);
    }

    private String write(Object body) {
        try {
            return json.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialise response", e);
        }
    }
}
