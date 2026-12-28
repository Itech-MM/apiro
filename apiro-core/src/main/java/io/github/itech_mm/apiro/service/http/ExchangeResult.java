package io.github.itech_mm.apiro.service.http;

import io.github.itech_framework.api_client.utils.response.RedirectHop;
import io.github.itech_framework.api_client.utils.response.SentRequest;
import io.github.itech_mm.apiro.model.ResponseData;
import java.util.List;

public record ExchangeResult(ResponseData response, SentRequest sent, List<RedirectHop> redirects,
                             boolean mocked, String mockRuleName, RequestPreparer.PreparedRequest prepared) {

    public ExchangeResult {
        redirects = redirects == null ? List.of() : List.copyOf(redirects);
        mockRuleName = mockRuleName == null ? "" : mockRuleName;
    }

    public ExchangeResult(ResponseData response, SentRequest sent, List<RedirectHop> redirects,
                          boolean mocked, String mockRuleName) {
        this(response, sent, redirects, mocked, mockRuleName, null);
    }

    public ExchangeResult(ResponseData response, SentRequest sent, List<RedirectHop> redirects) {
        this(response, sent, redirects, false, "", null);
    }

    public ExchangeResult withPrepared(RequestPreparer.PreparedRequest nextPrepared) {
        return new ExchangeResult(response, sent, redirects, mocked, mockRuleName, nextPrepared);
    }

    public static ExchangeResult mocked(ResponseData response, String mockRuleName) {
        return new ExchangeResult(response, null, List.of(), true, mockRuleName, null);
    }
}
