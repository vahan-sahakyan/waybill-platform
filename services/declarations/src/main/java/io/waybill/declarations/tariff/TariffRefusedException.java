package io.waybill.declarations.tariff;

import org.springframework.http.ProblemDetail;

/** The tariff service answered, but has no duty for these goods. */
public class TariffRefusedException extends RuntimeException {

    private final transient ProblemDetail problem;

    TariffRefusedException(ProblemDetail problem) {
        super(problem == null ? "No duty for these goods" : problem.getDetail());
        this.problem = problem;
    }

    public ProblemDetail problem() {
        return problem;
    }
}
