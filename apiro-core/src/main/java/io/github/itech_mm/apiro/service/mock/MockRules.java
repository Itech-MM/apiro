package io.github.itech_mm.apiro.service.mock;

import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MockRules {

	private static final Set<String> HOP_HEADERS = Set.of("connection", "keep-alive", "proxy-authenticate",
			"proxy-authorization", "te", "trailer", "transfer-encoding", "upgrade", "content-length", "date");

	private static final Pattern PATH_VAR = Pattern.compile("\\$\\{([A-Za-z_][A-Za-z0-9_.-]*)\\}");
	private static final Pattern JWT = Pattern.compile("eyJ[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{8,}\\.[A-Za-z0-9_-]{4,}");
	private static final Pattern KNOWN_PREFIX = Pattern
			.compile("\\b(?:ghp_[A-Za-z0-9]{20,}|gho_[A-Za-z0-9]{20,}|github_pat_[A-Za-z0-9_]{20,}|"
					+ "sk_live_[A-Za-z0-9]{16,}|sk_test_[A-Za-z0-9]{16,}|AIza[0-9A-Za-z_-]{20,}|"
					+ "AKIA[0-9A-Z]{16}|xox[baprs]-[A-Za-z0-9-]{12,})");
	private static final Pattern BEARER = Pattern.compile("(?i)Bearer\\s+(?!\\$\\{)[A-Za-z0-9._~+/=-]{20,}");
	private static final Pattern SECRET_JSON_FIELD = Pattern.compile(
			"(?i)\"(?:password|passwd|secret|client_secret|clientSecret|api_key|apiKey|access_token|accessToken|refresh_token|refreshToken|private_key|privateKey)\"\\s*:\\s*\"([^\"]{12,})\"");

	private MockRules() {
	}

	public static MockRule fromRequest(RequestItem request, ExchangeResult lastResult, String baseUrl,
			MockRule.Source source) {
		HttpMethod method = request == null ? HttpMethod.GET : request.method();
		String url = request == null ? "" : request.url();
		String path = extractPath(url, baseUrl);
		String name = request == null || request.name().isBlank()
				? (method == null ? "ANY" : method.name()) + " " + path
				: request.name().trim();
		MockResponse response = responseFrom(lastResult);
		return new MockRule(null, name, true, 0, source == null ? MockRule.Source.MANUAL : source, "",
				MockMatch.of(method, path), List.of(response), "", false);
	}

	public static String extractPath(String url, String baseUrl) {
		String full = MockEngine.path(url);
		String basePath = baseUrl == null || baseUrl.isBlank() ? "" : MockEngine.trimSlash(MockEngine.path(baseUrl));
		String relative = full;
		if (!basePath.isEmpty() && (full.equals(basePath) || full.startsWith(basePath + "/"))) {
			String rest = full.substring(basePath.length());
			relative = rest.isEmpty() ? "/" : rest;
		}
		String normalized = replaceVars(relative);
		return normalized.isBlank() ? "/" : (normalized.startsWith("/") ? normalized : "/" + normalized);
	}

	public static Optional<String> looksLikeSecret(String body) {
		if (body == null || body.isBlank()) {
			return Optional.empty();
		}
		if (JWT.matcher(body).find() || KNOWN_PREFIX.matcher(body).find() || BEARER.matcher(body).find()) {
			return Optional.of(
					"Response body looks like it contains a token or API key. Replace real credentials with placeholders or ${variables} before committing.");
		}
		Matcher field = SECRET_JSON_FIELD.matcher(body);
		while (field.find()) {
			String value = field.group(1);
			if (!value.contains("${") && !value.toLowerCase(Locale.ROOT).contains("example")
					&& !value.toLowerCase(Locale.ROOT).contains("placeholder")) {
				return Optional.of(
						"Response body contains a long literal secret/password field. Replace real values with placeholders or ${variables} before committing.");
			}
		}
		return Optional.empty();
	}

	private static MockResponse responseFrom(ExchangeResult result) {
		if (result == null || result.response() == null) {
			return MockResponse.of(200, "{}");
		}
		ResponseData data = result.response();
		List<KeyValue> headers = new ArrayList<>();
		for (KeyValue header : data.headers()) {
			if (!header.key().isBlank() && !HOP_HEADERS.contains(header.key().toLowerCase(Locale.ROOT))) {
				headers.add(KeyValue.of(header.key(), header.value()));
			}
		}
		return new MockResponse(data.status() > 0 ? data.status() : 200, headers, data.body(), 0, null);
	}

	public static String normalizeLineEndings(String text) {
		return text == null ? "" : text.replace("\r\n", "\n").replace('\r', '\n');
	}

	public static boolean sameRules(List<MockRule> first, List<MockRule> second) {
		List<MockRule> left = first == null ? List.of() : first;
		List<MockRule> right = second == null ? List.of() : second;
		if (left.size() != right.size()) {
			return false;
		}
		for (int i = 0; i < left.size(); i++) {
			if (!sameRule(left.get(i), right.get(i))) {
				return false;
			}
		}
		return true;
	}

	public static boolean sameRule(MockRule first, MockRule second) {
		if (first == second) {
			return true;
		}
		if (first == null || second == null) {
			return false;
		}
		if (!Objects.equals(first.id(), second.id())
				|| !Objects.equals(first.name(), second.name())
				|| first.enabled() != second.enabled()
				|| first.priority() != second.priority()
				|| first.source() != second.source()
				|| !Objects.equals(first.endpointId(), second.endpointId())
				|| !Objects.equals(first.match(), second.match())
				|| !Objects.equals(first.generatedHash(), second.generatedHash())
				|| first.edited() != second.edited()) {
			return false;
		}
		List<MockResponse> leftResponses = first.responses();
		List<MockResponse> rightResponses = second.responses();
		if (leftResponses.size() != rightResponses.size()) {
			return false;
		}
		for (int i = 0; i < leftResponses.size(); i++) {
			if (!sameResponse(leftResponses.get(i), rightResponses.get(i))) {
				return false;
			}
		}
		return true;
	}

	private static boolean sameResponse(MockResponse first, MockResponse second) {
		if (first == second) {
			return true;
		}
		if (first == null || second == null) {
			return false;
		}
		return first.status() == second.status()
				&& first.delayMillis() == second.delayMillis()
				&& Objects.equals(first.failure(), second.failure())
				&& Objects.equals(first.headers(), second.headers())
				&& normalizeLineEndings(first.body()).equals(normalizeLineEndings(second.body()));
	}

	private static String replaceVars(String path) {
		Matcher matcher = PATH_VAR.matcher(path);
		StringBuilder out = new StringBuilder();
		while (matcher.find()) {
			matcher.appendReplacement(out, Matcher.quoteReplacement("{" + matcher.group(1) + "}"));
		}
		matcher.appendTail(out);
		return out.toString();
	}
}
