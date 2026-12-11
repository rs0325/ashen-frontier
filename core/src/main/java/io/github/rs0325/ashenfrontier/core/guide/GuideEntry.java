package io.github.rs0325.ashenfrontier.core.guide;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.List;

/**
 * クライアントリソース {@code assets/<namespace>/ashen_frontier/guide/<id>.json} の1エントリ。
 * 個人端末「手引き」タブ、アイテムの Shift ツールチップ、JEI/EMI 情報ページの単一正本となる。
 */
public record GuideEntry(
        String id,
        String category,
        int order,
        String titleKey,
        String summaryKey,
        String icon,
        List<String> items,
        List<StackMatch> stackMatches,
        String research,
        String placementKey,
        List<Step> steps,
        List<String> troubleshootingKeys
) {
    /** 特定データコンポーネント値を持つアイテムスタックを優先的に紐付ける条件。 */
    public record StackMatch(String item, String component, String value) {}

    /** 操作手順の1ステップ（何を持って・どこを・どうすると・何が起きるか）。 */
    public record Step(String holdKey, String targetKey, String actionKey, String resultKey) {}

    /** 標準分野の表示順。未定義の分野は末尾にID順で並べる。 */
    public static final List<String> STANDARD_CATEGORIES = List.of(
            "basics_fire",
            "water",
            "agriculture",
            "armory_kinetics",
            "system"
    );

    public static int categoryRank(String category) {
        int idx = STANDARD_CATEGORIES.indexOf(category);
        return idx >= 0 ? idx : STANDARD_CATEGORIES.size();
    }

    /** JSONオブジェクトから手引きエントリを解析する。必須項目が欠落している場合は例外を投げる。 */
    public static GuideEntry parse(String id, JsonObject json) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("guide id must not be blank");
        }
        String category = requireNonBlankString(json, "category", id);
        int order = json.has("order") && json.get("order").isJsonPrimitive()
                ? json.get("order").getAsInt() : 100;
        String defaultPrefix = defaultKeyPrefix(id);
        String titleKey = optionalNonBlankString(json, "title");
        if (titleKey == null) titleKey = defaultPrefix + ".title";
        String summaryKey = optionalNonBlankString(json, "summary");
        String icon = requireNonBlankString(json, "icon", id);
        List<String> items = readStringList(json, "items");
        List<StackMatch> stackMatches = readStackMatches(json, id);
        String research = optionalNonBlankString(json, "research");
        String placementKey = optionalNonBlankString(json, "placement");

        List<Step> steps = new ArrayList<>();
        if (json.has("steps")) {
            if (!json.get("steps").isJsonArray()) {
                throw new IllegalArgumentException("guide " + id + ": 'steps' must be an array");
            }
            JsonArray stepArray = json.getAsJsonArray("steps");
            for (int i = 0; i < stepArray.size(); i++) {
                JsonElement el = stepArray.get(i);
                if (!el.isJsonObject()) {
                    throw new IllegalArgumentException("guide " + id + ": steps[" + i + "] must be an object");
                }
                JsonObject obj = el.getAsJsonObject();
                steps.add(new Step(
                        requireNonBlankString(obj, "hold", id + ".steps[" + i + "]"),
                        requireNonBlankString(obj, "target", id + ".steps[" + i + "]"),
                        requireNonBlankString(obj, "action", id + ".steps[" + i + "]"),
                        requireNonBlankString(obj, "result", id + ".steps[" + i + "]")
                ));
            }
        }
        List<String> troubleshooting = readStringList(json, "troubleshooting");

        return new GuideEntry(
                id,
                category,
                order,
                titleKey,
                summaryKey,
                icon,
                List.copyOf(items),
                List.copyOf(stackMatches),
                research,
                placementKey,
                List.copyOf(steps),
                List.copyOf(troubleshooting)
        );
    }

    private static List<StackMatch> readStackMatches(JsonObject json, String id) {
        if (!json.has("stack_matches") || json.get("stack_matches").isJsonNull()) return List.of();
        if (!json.get("stack_matches").isJsonArray()) {
            throw new IllegalArgumentException("guide " + id + ": 'stack_matches' must be an array");
        }
        List<StackMatch> result = new ArrayList<>();
        JsonArray arr = json.getAsJsonArray("stack_matches");
        for (int i = 0; i < arr.size(); i++) {
            JsonElement el = arr.get(i);
            if (!el.isJsonObject()) {
                throw new IllegalArgumentException("guide " + id + ": stack_matches[" + i + "] must be an object");
            }
            JsonObject obj = el.getAsJsonObject();
            String ctx = id + ".stack_matches[" + i + "]";
            result.add(new StackMatch(
                    requireNonBlankString(obj, "item", ctx),
                    requireNonBlankString(obj, "component", ctx),
                    requireNonBlankString(obj, "value", ctx)
            ));
        }
        return result;
    }

    private static String defaultKeyPrefix(String id) {
        int colon = id.indexOf(':');
        if (colon > 0) {
            String ns = id.substring(0, colon);
            String path = id.substring(colon + 1).replace('/', '.');
            return "guide." + ns + "." + path;
        }
        return "guide." + id.replace('/', '.');
    }

    private static String requireNonBlankString(JsonObject json, String field, String context) {
        String value = optionalNonBlankString(json, field);
        if (value == null) {
            throw new IllegalArgumentException("guide " + context + ": missing required string '" + field + "'");
        }
        return value;
    }

    private static String optionalNonBlankString(JsonObject json, String field) {
        if (!json.has(field) || json.get(field).isJsonNull()) return null;
        if (!json.get(field).isJsonPrimitive()) {
            throw new IllegalArgumentException("field '" + field + "' must be a string");
        }
        String s = json.get(field).getAsString().trim();
        return s.isEmpty() ? null : s;
    }

    private static List<String> readStringList(JsonObject json, String field) {
        if (!json.has(field) || json.get(field).isJsonNull()) return List.of();
        if (!json.get(field).isJsonArray()) {
            throw new IllegalArgumentException("field '" + field + "' must be an array");
        }
        List<String> result = new ArrayList<>();
        for (JsonElement el : json.getAsJsonArray(field)) {
            if (!el.isJsonPrimitive()) {
                throw new IllegalArgumentException("field '" + field + "' elements must be strings");
            }
            String s = el.getAsString().trim();
            if (!s.isEmpty()) result.add(s);
        }
        return result;
    }
}
