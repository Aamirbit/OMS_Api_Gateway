package com.oms.apiGateway.error;

import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.channels.ClosedChannelException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import java.util.concurrent.TimeoutException;

import io.netty.channel.ConnectTimeoutException;
import io.netty.handler.timeout.ReadTimeoutException;
import org.springframework.cloud.gateway.support.NotFoundException;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import reactor.netty.http.client.PrematureCloseException;

@Component
public class GatewayExceptionClassifier {

    public GatewayErrorCode classify(Throwable failure) {
        if (hasCause(failure, this::isTimeout)) {
            return GatewayErrorCode.GATEWAY_TIMEOUT;
        }
        if (hasCause(failure, this::isConnectionFailure)) {
            return GatewayErrorCode.UPSTREAM_UNAVAILABLE;
        }
        if (findCause(failure, NotFoundException.class) != null) {
            return GatewayErrorCode.SERVICE_UNAVAILABLE;
        }

        ResponseStatusException statusException = findCause(failure, ResponseStatusException.class);
        if (statusException != null) {
            int status = statusException.getStatusCode().value();
            if (status == 404) {
                return GatewayErrorCode.ROUTE_NOT_FOUND;
            }
            if (status == 503) {
                return GatewayErrorCode.SERVICE_UNAVAILABLE;
            }
            if (status == 504) {
                return GatewayErrorCode.GATEWAY_TIMEOUT;
            }
        }

        return GatewayErrorCode.INTERNAL_GATEWAY_ERROR;
    }

    private boolean isTimeout(Throwable failure) {
        return failure instanceof TimeoutException
                || failure instanceof SocketTimeoutException
                || failure instanceof ConnectTimeoutException
                || failure instanceof ReadTimeoutException;
    }

    private boolean isConnectionFailure(Throwable failure) {
        return failure instanceof ConnectException
                || failure instanceof UnknownHostException
                || failure instanceof NoRouteToHostException
                || failure instanceof ClosedChannelException
                || failure instanceof PrematureCloseException;
    }

    private boolean hasCause(Throwable failure, java.util.function.Predicate<Throwable> predicate) {
        return findCause(failure, predicate) != null;
    }

    private <T extends Throwable> T findCause(Throwable failure, Class<T> type) {
        Throwable match = findCause(failure, type::isInstance);
        return match == null ? null : type.cast(match);
    }

    private Throwable findCause(Throwable failure, java.util.function.Predicate<Throwable> predicate) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Throwable current = failure;
        while (current != null && visited.add(current)) {
            if (predicate.test(current)) {
                return current;
            }
            current = current.getCause();
        }
        return null;
    }
}
