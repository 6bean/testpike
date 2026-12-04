package com.sixbean.testpike.core.spec.domain.component;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Single curl command to a draft endpoint.
 * <p>Handles shell line continuations and quoted arguments, the common
 * method/header/data switches, and infers the method the way curl itself
 * does (explicit -X wins; -I means HEAD; any data flag means POST; GET
 * otherwise). Options that only change transfer behaviour are consumed with
 * their values and dropped, so a copy-paste from "Copy as cURL" from any
 * browser DevTools lands as one clean inventory endpoint.
 */
@Component
public class CurlCommandParser {

    /** Switches that take a following value which carries no contract semantics. */
    private static final Set<String> VALUE_OPTS = Set.of(
            "-o", "--output", "-m", "--max-time", "--connect-timeout", "-A", "--user-agent",
            "-e", "--referer", "-x", "--proxy", "-w", "--write-out", "-T", "--upload-file",
            "--resolve", "--retry", "--limit-rate", "--cacert", "-b", "--cookie",
            "--url", "-u", "--user", "--digest", "--data-urlencode");

    private static final Set<String> DATA_OPTS = Set.of(
            "-d", "--data", "--data-raw", "--data-binary", "--data-ascii");

    private final ContractMatchKeyRules rules;

    public CurlCommandParser(ContractMatchKeyRules rules) {
        this.rules = rules;
    }

    public ParsedApiSpec parse(String content) {
        List<String> tokens = tokenize(content.replace("\\\r\n", " ")
                .replace("\\\n", " ").trim());
        if (tokens.isEmpty()) {
            throw MaterialParsingSupport.refuse("The curl command is empty.");
        }
        int start = tokens.get(0).endsWith("curl") ? 1 : 0;

        String method = null;
        String url = null;
        boolean hasData = false;
        boolean formMode = false;
        boolean getFlag = false;
        boolean headFlag = false;
        List<String[]> headers = new ArrayList<>();

        for (int i = start; i < tokens.size(); i++) {
            String token = tokens.get(i);
            switch (token) {
                case "-X", "--request" -> {
                    if (i + 1 < tokens.size()) {
                        method = tokens.get(++i).toUpperCase(Locale.ROOT);
                    }
                }
                case "-H", "--header" -> {
                    if (i + 1 < tokens.size()) {
                        String pair = tokens.get(++i);
                        int colon = pair.indexOf(':');
                        if (colon > 0) {
                            headers.add(new String[] {pair.substring(0, colon).trim(),
                                    pair.substring(colon + 1).trim()});
                        }
                    }
                }
                case "-G", "--get" -> getFlag = true;
                case "-I", "--head" -> headFlag = true;
                case "-F", "--form" -> {
                    formMode = true;
                    hasData = true;
                    if (i + 1 < tokens.size()) {
                        i++;
                    }
                }
                case "--url" -> {
                    if (i + 1 < tokens.size()) {
                        url = tokens.get(++i);
                    }
                }
                default -> {
                    if (DATA_OPTS.contains(token)) {
                        hasData = true;
                        if (i + 1 < tokens.size()) {
                            i++;
                        }
                    } else if (token.startsWith("--data")) {
                        hasData = true;
                        if (!token.contains("=") && i + 1 < tokens.size()) {
                            i++;
                        }
                    } else if (VALUE_OPTS.contains(token)) {
                        if (i + 1 < tokens.size()) {
                            i++;
                        }
                    } else if (token.startsWith("-") && !token.equals("-")) {
                        // Unknown switch: assume value-taking only when joined form
                        // has no '='; a lone unknown flag is dropped.
                        if (!token.contains("=") && i + 1 < tokens.size()
                                && !tokens.get(i + 1).startsWith("-")) {
                            i++;
                        }
                    } else if (url == null) {
                        url = token;
                    }
                }
            }
        }

        if (url == null || url.isBlank()) {
            throw MaterialParsingSupport.refuse("No request URL found in the curl command.");
        }
        if (method == null) {
            method = headFlag ? "HEAD" : getFlag ? "GET" : hasData ? "POST" : "GET";
        }

        String host = MaterialParsingSupport.hostOf(url);
        if (host == null) {
            throw MaterialParsingSupport.refuse(
                    "The curl URL is not absolute (no scheme like https://); copy the full "
                            + "URL from DevTools.");
        }
        MaterialEndpointAccumulator acc = new MaterialEndpointAccumulator();
        String key = acc.touch(rules, method, MaterialParsingSupport.pathOf(url));
        MaterialParsingSupport.addQueryPairs(acc, key, MaterialParsingSupport.queryOf(url));
        String contentType = null;
        for (String[] header : headers) {
            if (MaterialParsingSupport.isNoiseHeader(header[0])) {
                continue;
            }
            if (header[0].toLowerCase(Locale.ROOT).equals("content-type")) {
                contentType = header[1];
            } else {
                acc.addParameter(key, new ApiParameter(header[0], "header", false,
                        "string", null, header[1]));
            }
        }
        if (contentType == null && formMode) {
            contentType = "multipart/form-data";
        }
        acc.setContentType(key, contentType);
        acc.setTitle(key, method + " " + MaterialParsingSupport.pathOf(url));
        return new ParsedApiSpec("curl", host, null, acc.build());
    }

    /** Shell-like tokenizer honouring single/double quotes and backslash escapes. */
    private static List<String> tokenize(String command) {
        List<String> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inToken = false;
        char quote = 0;
        for (int i = 0; i < command.length(); i++) {
            char c = command.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"' && i + 1 < command.length()) {
                    current.append(command.charAt(++i));
                } else if (c == quote) {
                    quote = 0;
                } else {
                    current.append(c);
                }
            } else if (c == '\'' || c == '"') {
                quote = c;
                inToken = true;
            } else if (Character.isWhitespace(c)) {
                if (inToken) {
                    out.add(current.toString());
                    current.setLength(0);
                    inToken = false;
                }
            } else {
                current.append(c);
                inToken = true;
            }
        }
        if (inToken) {
            out.add(current.toString());
        }
        return out;
    }
}
