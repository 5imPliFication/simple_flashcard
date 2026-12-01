package com.simpleflashcard.mcp;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;

import com.simpleflashcard.config.AppProperties;
import com.simpleflashcard.exception.ApiException;
import com.simpleflashcard.model.User;
import com.simpleflashcard.service.ApiTokenService;

/**
 * Model Context Protocol endpoint (Streamable HTTP transport, stateless, JSON responses only).
 * AI assistants connect with {@code Authorization: Bearer sfc_...}, a personal access token from Settings.
 * Sessions, server-sent events and server-to-client requests aren't needed for plain tools, so they're left out.
 */
@RestController
public class McpController {

    static final List<String> PROTOCOL_VERSIONS = List.of("2025-06-18", "2025-03-26", "2024-11-05");
    private static final String INSTRUCTIONS = """
            Simple Flashcard: the user's flashcard decks and study progress.
            Use get_deck to see a deck's cards and their ids. To quiz the user, pick cards (get_card_progress shows \
            which are weak or new), ask one at a time, then save the results with record_answers.""";
    private static final Logger log = LoggerFactory.getLogger(McpController.class);

    private final McpTools tools;
    private final ApiTokenService tokens;
    private final ObjectMapper json;
    private final String allowedOrigin;

    public McpController(McpTools tools, ApiTokenService tokens, ObjectMapper json, AppProperties props) {
        this.tools = tools;
        this.tokens = tokens;
        this.json = json;
        URI base = URI.create(props.baseUrlWithoutSlash());
        this.allowedOrigin = base.getScheme() + "://" + base.getAuthority();
    }

    /** No server-initiated stream is offered. */
    @GetMapping("/mcp")
    public ResponseEntity<Void> stream() {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED).header(HttpHeaders.ALLOW, "POST").build();
    }

    @PostMapping(path = "/mcp", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> handle(@RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String auth,
            @RequestHeader(value = HttpHeaders.ORIGIN, required = false) String origin,
            @RequestBody Object body) {
        // The spec asks servers to check Origin, against DNS rebinding. Non-browser clients don't send one.
        if (origin != null && !origin.equals(allowedOrigin)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(error(null, -32600, "Origin not allowed."));
        }
        Optional<User> user = auth != null && auth.regionMatches(true, 0, "Bearer ", 0, 7)
                ? tokens.authenticate(auth.substring(7).strip()) : Optional.empty();
        if (user.isEmpty()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header(HttpHeaders.WWW_AUTHENTICATE, "Bearer realm=\"simple-flashcard\"")
                    .body(error(null, -32001, "Missing or invalid access token. Create one in Settings."));
        }
        if (user.get().getHandle() == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(error(null, -32001, "Choose a handle first."));
        }
        if (!(body instanceof Map<?, ?> raw)) {
            return ResponseEntity.badRequest().body(error(null, -32600, "Send one JSON-RPC message per request."));
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> msg = (Map<String, Object>) raw;
        Object id = msg.get("id");
        Object method = msg.get("method");
        if (!msg.containsKey("id") || method == null) {
            // A notification (e.g. notifications/initialized) or a response: nothing to answer.
            return ResponseEntity.accepted().build();
        }
        Map<String, Object> params = msg.get("params") instanceof Map<?, ?> p ? cast(p) : Map.of();
        return ResponseEntity.ok(switch (String.valueOf(method)) {
            case "initialize" -> result(id, initialize(params));
            case "ping" -> result(id, Map.of());
            case "tools/list" -> result(id, Map.of("tools", tools.definitions()));
            case "tools/call" -> call(id, user.get(), params);
            default -> error(id, -32601, "Method not found: " + method);
        });
    }

    private static Map<String, Object> initialize(Map<String, Object> params) {
        Object asked = params.get("protocolVersion");
        String version = PROTOCOL_VERSIONS.contains(asked) ? (String) asked : PROTOCOL_VERSIONS.getFirst();
        return Map.of("protocolVersion", version,
                "capabilities", Map.of("tools", Map.of("listChanged", false)),
                "serverInfo", Map.of("name", "simple-flashcard", "title", "Simple Flashcard", "version", "0.1.0"),
                "instructions", INSTRUCTIONS);
    }

    private Map<String, Object> call(Object id, User user, Map<String, Object> params) {
        McpTools.Tool tool = tools.find(String.valueOf(params.get("name")));
        if (tool == null) {
            return error(id, -32602, "Unknown tool: " + params.get("name"));
        }
        Map<String, Object> args = params.get("arguments") instanceof Map<?, ?> a ? cast(a) : Map.of();
        try {
            return result(id, Map.of("content", List.of(text(json.writeValueAsString(tool.handler().apply(user, args)))),
                    "isError", false));
        } catch (ApiException e) {
            return toolError(id, e.getMessage());
        } catch (OptimisticLockingFailureException e) {
            return toolError(id, "The deck was changed at the same time. Try again.");
        } catch (DuplicateKeyException e) {
            return toolError(id, "That already exists.");
        } catch (JacksonException | IllegalArgumentException e) {
            return toolError(id, "Invalid arguments for " + tool.name() + ". Check them against the tool's input schema.");
        } catch (RuntimeException e) {
            log.error("MCP tool {} failed", tool.name(), e);
            return toolError(id, "Something went wrong on the server.");
        }
    }

    // ---------- JSON-RPC ----------

    private static Map<String, Object> text(String s) {
        return Map.of("type", "text", "text", s);
    }

    private static Map<String, Object> toolError(Object id, String message) {
        return result(id, Map.of("content", List.of(text(message)), "isError", true));
    }

    private static Map<String, Object> result(Object id, Object result) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("result", result);
        return m;
    }

    private static Map<String, Object> error(Object id, int code, String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("jsonrpc", "2.0");
        m.put("id", id);
        m.put("error", Map.of("code", code, "message", message));
        return m;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> m) {
        return (Map<String, Object>) m;
    }
}
