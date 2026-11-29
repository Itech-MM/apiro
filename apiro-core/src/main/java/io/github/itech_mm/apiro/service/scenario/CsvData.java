package io.github.itech_mm.apiro.service.scenario;

import io.github.itech_mm.apiro.model.DatasetConfig;
import io.github.itech_mm.apiro.model.Variable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CsvData {

    public record Table(List<String> columns, List<Map<String, String>> rows) {

        public Table {
            columns = columns == null ? List.of() : List.copyOf(columns);
            if (rows == null) {
                rows = List.of();
            } else {
                List<Map<String, String>> copied = new ArrayList<>(rows.size());
                for (Map<String, String> row : rows) {
                    copied.add(row == null ? Map.of() : Map.copyOf(row));
                }
                rows = List.copyOf(copied);
            }
        }

        public boolean isEmpty() {
            return rows.isEmpty();
        }

        public int size() {
            return rows.size();
        }
    }

    private CsvData() {
    }

    public static Table read(Path path, DatasetConfig config) throws IOException {
        if (path == null) {
            throw new IOException("CSV file path is empty");
        }
        String content = Files.readString(path, StandardCharsets.UTF_8);
        String delimiter = config == null ? "," : config.delimiter();
        boolean hasHeader = config == null || config.hasHeader();
        Table parsed = parse(content, delimiter, hasHeader);
        if (config == null) {
            return parsed;
        }
        return slice(parsed, config.startRow(), config.endRow());
    }

    public static Table parse(String content, String delimiter, boolean hasHeader) {
        if (content == null || content.isEmpty()) {
            return new Table(List.of(), List.of());
        }
        String clean = content.charAt(0) == '\uFEFF' ? content.substring(1) : content;
        char sep = resolveDelimiter(delimiter);
        List<List<String>> rawRows = parseRecords(clean, sep);
        while (!rawRows.isEmpty() && isSingleEmptyCell(rawRows.get(rawRows.size() - 1))) {
            rawRows.remove(rawRows.size() - 1);
        }
        if (rawRows.isEmpty()) {
            return new Table(List.of(), List.of());
        }
        int width = 0;
        for (List<String> row : rawRows) {
            width = Math.max(width, row.size());
        }
        if (width == 0) {
            return new Table(List.of(), List.of());
        }
        List<String> columns;
        int dataStart;
        if (hasHeader) {
            columns = normalizeHeaders(rawRows.get(0), width);
            dataStart = 1;
        } else {
            columns = generatedHeaders(width);
            dataStart = 0;
        }
        List<Map<String, String>> mapped = new ArrayList<>();
        for (int r = dataStart; r < rawRows.size(); r++) {
            List<String> record = rawRows.get(r);
            Map<String, String> rowMap = new LinkedHashMap<>();
            for (int c = 0; c < columns.size(); c++) {
                String value = c < record.size() ? record.get(c) : "";
                rowMap.put(columns.get(c), value);
            }
            mapped.add(rowMap);
        }
        return new Table(columns, mapped);
    }

    public static Table slice(Table table, int startRow, int endRow) {
        if (table == null || table.rows().isEmpty()) {
            return table == null ? new Table(List.of(), List.of()) : table;
        }
        int total = table.rows().size();
        int from = startRow > 0 ? Math.min(startRow - 1, total) : 0;
        int to = endRow > 0 ? Math.min(endRow, total) : total;
        if (from >= to) {
            return new Table(table.columns(), List.of());
        }
        return new Table(table.columns(), table.rows().subList(from, to));
    }

    public static List<Variable> rowVariables(int rowIndex, int totalRows, Map<String, String> row) {
        List<Variable> vars = new ArrayList<>();
        if (row != null) {
            row.forEach((key, value) -> {
                if (key != null && !key.isBlank()) {
                    vars.add(Variable.of(key, value == null ? "" : value));
                }
            });
        }
        vars.add(Variable.of("_row", String.valueOf(rowIndex + 1)));
        vars.add(Variable.of("_index", String.valueOf(rowIndex)));
        vars.add(Variable.of("_total", String.valueOf(totalRows)));
        return vars;
    }

    public static List<String> variableNames(List<String> columns) {
        Set<String> names = new LinkedHashSet<>();
        if (columns != null) {
            for (String column : columns) {
                if (column != null && !column.isBlank()) {
                    names.add(column.trim());
                }
            }
        }
        names.add("_row");
        names.add("_index");
        names.add("_total");
        return List.copyOf(names);
    }

    private static char resolveDelimiter(String delimiter) {
        if (delimiter == null || delimiter.isEmpty()) {
            return ',';
        }
        if ("\\t".equals(delimiter) || "\t".equals(delimiter) || "tab".equalsIgnoreCase(delimiter)) {
            return '\t';
        }
        return delimiter.charAt(0);
    }

    private static List<List<String>> parseRecords(String text, char sep) {
        List<List<String>> records = new ArrayList<>();
        List<String> currentRow = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean inQuotes = false;
        boolean quoteStart = true;
        int n = text.length();
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < n && text.charAt(i + 1) == '"') {
                        field.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    field.append(c);
                }
                continue;
            }
            if (c == '"' && quoteStart && field.length() == 0) {
                inQuotes = true;
                quoteStart = false;
            } else if (c == sep) {
                currentRow.add(field.toString());
                field.setLength(0);
                quoteStart = true;
            } else if (c == '\r' || c == '\n') {
                if (c == '\r' && i + 1 < n && text.charAt(i + 1) == '\n') {
                    i++;
                }
                currentRow.add(field.toString());
                records.add(currentRow);
                currentRow = new ArrayList<>();
                field.setLength(0);
                quoteStart = true;
            } else {
                field.append(c);
                quoteStart = false;
            }
        }
        if (field.length() > 0 || !currentRow.isEmpty()) {
            currentRow.add(field.toString());
            records.add(currentRow);
        }
        return records;
    }

    private static boolean isSingleEmptyCell(List<String> row) {
        return row.size() == 1 && row.get(0).isEmpty();
    }

    private static List<String> normalizeHeaders(List<String> headerRow, int width) {
        List<String> names = new ArrayList<>(width);
        Set<String> used = new LinkedHashSet<>();
        for (int i = 0; i < width; i++) {
            String raw = i < headerRow.size() ? headerRow.get(i).trim() : "";
            String base = raw.isEmpty() ? "col" + (i + 1) : raw;
            String candidate = base;
            int suffix = 2;
            while (!used.add(candidate)) {
                candidate = base + "_" + suffix;
                suffix++;
            }
            names.add(candidate);
        }
        return names;
    }

    private static List<String> generatedHeaders(int width) {
        List<String> names = new ArrayList<>(width);
        for (int i = 0; i < width; i++) {
            names.add("col" + (i + 1));
        }
        return names;
    }
}
