package io.github.itech_mm.apiro.cli;

import io.github.itech_mm.apiro.model.BodyOverride;
import io.github.itech_mm.apiro.model.BodyType;
import io.github.itech_mm.apiro.model.FieldOverride;
import io.github.itech_mm.apiro.model.KeyValue;
import io.github.itech_mm.apiro.model.RequestBody;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

record SendChanges(BodyOverride body, List<KeyValue> query, List<KeyValue> headers) {

    static final String BODY = "--body";
    static final String BODY_FILE = "--body-file";
    static final String SET = "--set";
    static final String REMOVE = "--remove";
    static final String QUERY = "--query";
    static final String HEADER = "--header";
    static final String HEADER_SHORT = "-H";

    static SendChanges of(Arguments arguments, RequestBody saved) {
        List<KeyValue> query = new ArrayList<>();
        arguments.values(QUERY).forEach(text -> query.add(pair(text, '=', QUERY + " name=value")));
        List<KeyValue> headers = new ArrayList<>();
        List<String> given = new ArrayList<>(arguments.values(HEADER));
        given.addAll(arguments.values(HEADER_SHORT));
        given.forEach(text -> headers.add(pair(text, ':', HEADER + " \"Name: value\"")));
        return new SendChanges(body(arguments, saved), List.copyOf(query), List.copyOf(headers));
    }

    private static KeyValue pair(String text, char separator, String expected) {
        int at = text.indexOf(separator);
        String name = at < 0 ? "" : text.substring(0, at).trim();
        if (name.isEmpty()) {
            throw new CliException("Expected " + expected + ", got: " + text);
        }
        String value = text.substring(at + 1);
        return KeyValue.of(name, separator == ':' ? value.trim() : value);
    }

    private static BodyOverride body(Arguments arguments, RequestBody saved) {
        String text = arguments.value(BODY);
        String file = arguments.value(BODY_FILE);
        List<FieldOverride> fields = new ArrayList<>();
        arguments.values(SET).forEach(assignment -> fields.add(field(assignment)));
        arguments.values(REMOVE).forEach(path ->
                fields.add(FieldOverride.of(path, FieldOverride.ValueType.REMOVE, "")));
        boolean replace = text != null || file != null;
        if (text != null && file != null) {
            throw new CliException("Use " + BODY + " or " + BODY_FILE + ", not both");
        }
        if (replace && !fields.isEmpty()) {
            throw new CliException(SET + " and " + REMOVE + " change the saved body, so they cannot be used with "
                    + BODY + " or " + BODY_FILE);
        }
        if (replace) {
            if (saved.type() != BodyType.NONE && !saved.type().isText()) {
                throw new CliException("This request has a " + saved.type() + " body. " + BODY + " and " + BODY_FILE
                        + " only replace text bodies.");
            }
            return BodyOverride.replace(text != null ? text : read(file));
        }
        if (fields.isEmpty()) {
            return null;
        }
        if (saved.type() != BodyType.NONE && saved.type() != BodyType.JSON) {
            throw new CliException("This request has a " + saved.type() + " body. " + SET + " and " + REMOVE
                    + " only work on JSON bodies.");
        }
        return BodyOverride.patch(fields);
    }

    private static FieldOverride field(String assignment) {
        int equals = assignment.indexOf('=');
        boolean json = equals > 0 && assignment.charAt(equals - 1) == ':';
        String path = equals < 0 ? "" : assignment.substring(0, json ? equals - 1 : equals).trim();
        if (path.isEmpty()) {
            throw new CliException("Expected " + SET + " path=value or path:=value, got: " + assignment);
        }
        return FieldOverride.of(path, json ? FieldOverride.ValueType.JSON : FieldOverride.ValueType.STRING,
                assignment.substring(equals + 1));
    }

    private static String read(String file) {
        try {
            Path path = Path.of(file);
            if (!Files.isRegularFile(path)) {
                throw new CliException("Body file not found: " + file);
            }
            String text = Files.readString(path);
            return text.startsWith("﻿") ? text.substring(1) : text;
        } catch (InvalidPathException error) {
            throw new CliException("Invalid body file path: " + file);
        } catch (CharacterCodingException error) {
            throw new CliException("Cannot read " + file + ": save it as UTF-8");
        } catch (IOException error) {
            throw new CliException("Cannot read " + file + ": " + error.getMessage());
        }
    }
}
