package io.github.itech_mm.apiro.service.http;

import io.github.itech_framework.api_client.utils.CancelToken;
import io.github.itech_mm.apiro.service.http.RequestPreparer.PreparedRequest;

public interface RequestTransport {

    SendOutcome send(PreparedRequest request, CancelToken token, boolean sslVerification, boolean cookiesEnabled);
}
