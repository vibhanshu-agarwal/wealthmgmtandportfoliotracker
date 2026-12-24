package com.wealth.market.adapter.out.yahoo;

import io.netty.handler.timeout.ReadTimeoutException;
import org.springframework.web.reactive.function.client.WebClientRequestException;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import java.io.IOException;
import java.util.function.Predicate;

/** Decides whether another try can help. Named in the retry settings of application.yml. */
public class TemporaryYahooFailure implements Predicate<Throwable> {

    @Override
    public boolean test(Throwable failure) {
        if (failure instanceof WebClientResponseException answer) {
            int status = answer.getStatusCode().value();
            return status == 429 || status >= 500 || brokeOff(answer);
        }
        // No connection, or no answer in time
        return failure instanceof WebClientRequestException;
    }

    /** The answer began, usually with status 200, and then stopped. */
    private static boolean brokeOff(WebClientResponseException answer) {
        return answer.getCause() instanceof ReadTimeoutException || answer.getCause() instanceof IOException;
    }
}
