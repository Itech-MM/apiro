package io.github.itech_mm.apiro.service.mock;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import io.github.itech_mm.apiro.model.Assertion;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.HttpMethod;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.MockMatch;
import io.github.itech_mm.apiro.model.MockResponse;
import io.github.itech_mm.apiro.model.MockRule;
import io.github.itech_mm.apiro.model.RequestBody;
import io.github.itech_mm.apiro.model.RequestItem;
import io.github.itech_mm.apiro.model.ResponseData;
import io.github.itech_mm.apiro.service.http.ExchangeResult;
import io.github.itech_mm.apiro.service.scenario.ResponseContext;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class MockRules {

	private static final int MAX_CASE_JSON_DEPTH = 2;
	private static final int MAX_CASE_BODY_ASSERTIONS = 8;
	private static final Pattern SIMPLE_JSON_KEY = Pattern.compile("[A-Za-z_][A-Za-z0-9_-]*");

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

	public static MockRule fromRequestCase(RequestItem request, ExchangeResult lastResult, String baseUrl,
			UnaryOperator<String> resolver, MockRule.Source source) {
		UnaryOperator<String> resolve = resolver == null ? UnaryOperator.identity() : resolver;
		HttpMethod method = request == null ? HttpMethod.GET : request.method();
		String sentUri = lastResult != null && lastResult.sent() != null && lastResult.sent().uri() != null
				&& !lastResult.sent().uri().isBlank() ? lastResult.sent().uri() : null;
		String rawUrl = request == null ? "" : request.url();
		String resolvedUrl = sentUri != null ? sentUri : resolve.apply(rawUrl);
		String path = extractPath(resolvedUrl, baseUrl);
		List<KeyValue> query = sentUri != null
				? MockEngine.query(sentUri)
				: resolvedQuery(request, resolvedUrl, resolve);
		List<KeyValue> headers = resolvedHeaders(request, resolve);
		List<Assertion> bodyConditions = extractBodyAssertions(request == null ? RequestBody.none() : request.body(),
				resolve);
		MockResponse response = responseFrom(lastResult);
		String baseName = request == null || request.name().isBlank()
				? (method == null ? "ANY" : method.name()) + " " + path
				: request.name().trim();
		String caseName = lastResult != null && lastResult.response() != null
				? baseName + " (" + response.status() + ")"
				: baseName + " case";
		MockMatch match = new MockMatch(method, path, query, headers, bodyConditions);
		return new MockRule(null, caseName, true, 0, source == null ? MockRule.Source.MANUAL : source, "",
				match, List.of(response), "", false);
	}

	public static List<MockRule> findSameTargetCandidates(List<MockRule> rules, MockMatch target) {
		if (rules == null || rules.isEmpty() || target == null) {
			return List.of();
		}
		String wantedPath = normalizeTargetPath(target.path());
		return rules.stream()
				.filter(rule -> rule.match().method() == target.method()
						&& normalizeTargetPath(rule.match().path()).equals(wantedPath))
				.sorted(MockEngine.RULE_ORDER)
				.toList();
	}

	public static Optional<MockRule> findSameTarget(List<MockRule> rules, MockMatch target) {
		List<MockRule> candidates = findSameTargetCandidates(rules, target);
		if (candidates.isEmpty()) {
			return Optional.empty();
		}
		return candidates.stream()
				.filter(rule -> MockEngine.conditionCount(rule.match()) == 0)
				.findFirst()
				.or(() -> Optional.of(candidates.get(0)));
	}

	public static MockRule withAppendedResponse(MockRule existing, MockResponse next) {
		List<MockResponse> updated = new ArrayList<>(existing.responses());
		updated.add(next);
		return withEditedResponses(existing, updated);
	}

	public static MockRule withReplacedResponse(MockRule existing, MockResponse next) {
		return withEditedResponses(existing, List.of(next));
	}

	private static MockRule withEditedResponses(MockRule existing, List<MockResponse> responses) {
		boolean edited = existing.edited() || existing.source() == MockRule.Source.MANIFEST;
		return new MockRule(existing.id(), existing.name(), existing.enabled(), existing.priority(),
				existing.source(), existing.endpointId(), existing.match(), responses,
				existing.generatedHash(), edited, existing.drift(), existing.latestManifest());
	}

	public static List<MockRule> replaceRule(List<MockRule> rules, MockRule updated) {
		List<MockRule> next = new ArrayList<>(rules == null ? List.of() : rules);
		for (int i = 0; i < next.size(); i++) {
			if (next.get(i).id().equals(updated.id())) {
				next.set(i, updated);
				return next;
			}
		}
		next.add(updated);
		return next;
	}

	public static Map<String, MockRule> shadowedBy(List<MockRule> rules) {
		if (rules == null || rules.size() < 2) {
			return Map.of();
		}
		List<MockRule> ordered = rules.stream()
				.filter(MockRule::enabled)
				.sorted(MockEngine.RULE_ORDER)
				.toList();
		Map<String, MockRule> shadowed = new LinkedHashMap<>();
		for (int i = 0; i < ordered.size(); i++) {
			MockRule target = ordered.get(i);
			for (int j = 0; j < i; j++) {
				MockRule earlier = ordered.get(j);
				if (shadows(earlier.match(), target.match())) {
					shadowed.put(target.id(), earlier);
					break;
				}
			}
		}
		return Map.copyOf(shadowed);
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
				|| first.edited() != second.edited()
				|| first.drift() != second.drift()
				|| !sameSnapshot(first.latestManifest(), second.latestManifest())) {
			return false;
		}
		return sameResponses(first.responses(), second.responses());
	}

	private static boolean sameSnapshot(MockRule.ManifestSnapshot first, MockRule.ManifestSnapshot second) {
		if (first == second) {
			return true;
		}
		if (first == null || second == null) {
			return false;
		}
		return Objects.equals(first.name(), second.name())
				&& Objects.equals(first.match(), second.match())
				&& Objects.equals(first.generatedHash(), second.generatedHash())
				&& sameResponses(first.responses(), second.responses());
	}

	private static boolean sameResponses(List<MockResponse> leftResponses, List<MockResponse> rightResponses) {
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

	public static Optional<String> caseHeaderValue(MockRule rule) {
		if (rule == null || rule.match() == null) {
			return Optional.empty();
		}
		for (KeyValue header : rule.match().headers()) {
			if (header.enabled() && "x-mock-case".equalsIgnoreCase(header.key().trim())
					&& !header.value().isBlank()) {
				return Optional.of(header.value().trim());
			}
		}
		return Optional.empty();
	}

	private static List<KeyValue> resolvedQuery(RequestItem request, String resolvedUrl, UnaryOperator<String> resolve) {
		List<KeyValue> found = new ArrayList<>(MockEngine.query(resolvedUrl));
		if (request == null) {
			return found;
		}
		for (KeyValue item : request.query()) {
			if (!item.enabled() || item.key().isBlank()) {
				continue;
			}
			String key = resolve.apply(item.key());
			String value = resolve.apply(item.value());
			if (found.stream().noneMatch(existing -> existing.key().equals(key) && existing.value().equals(value))) {
				found.add(KeyValue.of(key, value));
			}
		}
		return found;
	}

	private static List<KeyValue> resolvedHeaders(RequestItem request, UnaryOperator<String> resolve) {
		if (request == null || request.headers().isEmpty()) {
			return List.of();
		}
		Map<String, KeyValue> deduped = new LinkedHashMap<>();
		for (KeyValue item : request.headers()) {
			if (!item.enabled()) {
				continue;
			}
			String key = resolve.apply(item.key()).trim();
			String lower = key.toLowerCase(Locale.ROOT);
			if (key.isEmpty() || HOP_HEADERS.contains(lower) || "host".equals(lower)) {
				continue;
			}
			deduped.put(lower, KeyValue.of(key, resolve.apply(item.value())));
		}
		return List.copyOf(deduped.values());
	}

	private static List<Assertion> extractBodyAssertions(RequestBody body, UnaryOperator<String> resolve) {
		if (body == null || body.type() == BodyType.NONE) {
			return List.of();
		}
		if (body.type().isText()) {
			String text = resolve.apply(body.text());
			if (text == null || text.isBlank()) {
				return List.of();
			}
			String trimmed = text.trim();
			if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
				try {
					JsonElement parsed = JsonParser.parseString(trimmed);
					if (parsed.isJsonObject()) {
						List<Assertion> assertions = new ArrayList<>();
						collectJsonAssertions("$", parsed.getAsJsonObject(), 0, assertions);
						return assertions;
					}
					if (parsed.isJsonArray()) {
						List<Assertion> assertions = new ArrayList<>();
						collectJsonArrayAssertions("$", parsed.getAsJsonArray(), 0, assertions);
						if (!assertions.isEmpty()) {
							return assertions;
						}
					}
				} catch (JsonParseException ignored) {
					// Fall through to raw body equality if JSON is invalid (e.g., malformed payload test case).
				}
			}
			return List.of(new Assertion(Assertion.Source.BODY, "", Assertion.Operator.EQUALS, text));
		}
		if (body.type() == BodyType.FORM || body.type() == BodyType.MULTIPART) {
			Optional<JsonObject> structured = MockEngine.structuredBodyJson(body, resolve);
			if (structured.isPresent()) {
				List<Assertion> assertions = new ArrayList<>();
				collectJsonAssertions("$", structured.get(), 0, assertions);
				return assertions;
			}
		}
		return List.of();
	}

	private static void collectJsonAssertions(String parentPath, JsonObject object, int depth, List<Assertion> out) {
		if (depth >= MAX_CASE_JSON_DEPTH || out.size() >= MAX_CASE_BODY_ASSERTIONS) {
			return;
		}
		for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
			if (out.size() >= MAX_CASE_BODY_ASSERTIONS) {
				return;
			}
			String childPath = jsonPathChild(parentPath, entry.getKey());
			JsonElement val = entry.getValue();
			if (val == null || val.isJsonNull() || val.isJsonPrimitive()) {
				String expected = val == null ? "null" : ResponseContext.text(val);
				out.add(new Assertion(Assertion.Source.JSON_PATH, childPath, Assertion.Operator.EQUALS, expected));
			} else if (val.isJsonObject()) {
				collectJsonAssertions(childPath, val.getAsJsonObject(), depth + 1, out);
			} else if (val.isJsonArray()) {
				collectJsonArrayAssertions(childPath, val.getAsJsonArray(), depth + 1, out);
			}
		}
	}

	private static void collectJsonArrayAssertions(String parentPath, JsonArray array, int depth, List<Assertion> out) {
		if (depth >= MAX_CASE_JSON_DEPTH || out.size() >= MAX_CASE_BODY_ASSERTIONS) {
			return;
		}
		for (int i = 0; i < array.size() && out.size() < MAX_CASE_BODY_ASSERTIONS; i++) {
			String itemPath = parentPath + "[" + i + "]";
			JsonElement val = array.get(i);
			if (val == null || val.isJsonNull() || val.isJsonPrimitive()) {
				String expected = val == null ? "null" : ResponseContext.text(val);
				out.add(new Assertion(Assertion.Source.JSON_PATH, itemPath, Assertion.Operator.EQUALS, expected));
			} else if (val.isJsonObject()) {
				collectJsonAssertions(itemPath, val.getAsJsonObject(), depth + 1, out);
			} else if (val.isJsonArray()) {
				collectJsonArrayAssertions(itemPath, val.getAsJsonArray(), depth + 1, out);
			}
		}
	}

	private static String jsonPathChild(String parent, String key) {
		if (SIMPLE_JSON_KEY.matcher(key).matches()) {
			return parent + "." + key;
		}
		if (!key.contains("'")) {
			return parent + "['" + key + "']";
		}
		return parent + "[\"" + key + "\"]";
	}

	public static String normalizeTargetPath(String path) {
		if (path == null || path.isBlank()) {
			return "/";
		}
		String trimmed = MockEngine.trimSlash(path.trim());
		if (trimmed.isEmpty()) {
			return "/";
		}
		return trimmed.startsWith("/") ? trimmed : "/" + trimmed;
	}

	private static boolean shadows(MockMatch earlier, MockMatch later) {
		if (earlier.method() != null && earlier.method() != later.method()) {
			return false;
		}
		if (!pathSubsumes(earlier.path(), later.path())) {
			return false;
		}
		if (MockEngine.conditionCount(earlier) == 0) {
			return true;
		}
		return Objects.equals(enabledConditions(earlier.query()), enabledConditions(later.query()))
				&& Objects.equals(enabledConditions(earlier.headers()), enabledConditions(later.headers()))
				&& Objects.equals(lowerNames(earlier.absentHeaders()), lowerNames(later.absentHeaders()))
				&& Objects.equals(earlier.body(), later.body());
	}

	private static List<KeyValue> enabledConditions(List<KeyValue> items) {
		return items.stream().filter(kv -> kv.enabled() && !kv.key().isBlank()).toList();
	}

	private static List<String> lowerNames(List<String> names) {
		return names.stream().map(name -> name.toLowerCase(Locale.ROOT)).sorted().toList();
	}

	private static boolean pathSubsumes(String general, String specific) {
		if (general.isBlank() || specific.isBlank()) {
			return false;
		}
		String[] g = MockEngine.segments(general);
		String[] s = MockEngine.segments(specific);
		for (int i = 0; i < g.length; i++) {
			if (g[i].equals("**") && i == g.length - 1) {
				return true;
			}
			if (i >= s.length) {
				return false;
			}
			if (s[i].equals("**") && !MockEngine.isWildcardSegment(g[i])) {
				return false;
			}
			if (MockEngine.isWildcardSegment(g[i])) {
				continue;
			}
			if (MockEngine.isWildcardSegment(s[i])) {
				return false;
			}
			if (!g[i].equals(s[i])) {
				return false;
			}
		}
		return g.length == s.length;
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
