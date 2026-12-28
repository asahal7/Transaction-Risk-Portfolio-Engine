package com.abdimaalik.portfolio.api;

import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;

/** Builds the one error format every endpoint uses: RFC 9457 problem details plus a stable code. */
final class Problems {

    private Problems() {
    }

    static ProblemDetail create(HttpStatusCode status, String code, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setProperty("code", code);
        return problem;
    }
}
