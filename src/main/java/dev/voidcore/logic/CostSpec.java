package dev.voidcore.logic;

import java.util.Objects;

/** Pure upgrade material requirement, identified by a canonical resource id. */
public record CostSpec(String item, String tag, int count) {
    public static final int MAX_COUNT = 2304;

    public CostSpec {
        if ((item == null) == (tag == null)) {
            throw new IllegalArgumentException("A cost must have exactly one item or tag id");
        }
        if (count <= 0 || count > MAX_COUNT) {
            throw new IllegalArgumentException("Cost count must be between 1 and " + MAX_COUNT);
        }
        item = item == null ? null : canonicalId(item);
        tag = tag == null ? null : canonicalId(tag);
    }

    public static CostSpec ofItem(String item, int count) {
        return new CostSpec(Objects.requireNonNull(item), null, count);
    }

    public static CostSpec ofTag(String tag, int count) {
        return new CostSpec(null, Objects.requireNonNull(tag), count);
    }

    public boolean isTag() {
        return tag != null;
    }

    public String id() {
        return isTag() ? tag : item;
    }

    public String describe() {
        return count + "x " + (isTag() ? "#" + tag : item);
    }

    private static String canonicalId(String value) {
        Objects.requireNonNull(value, "id");
        int separator = value.indexOf(':');
        if (separator != value.lastIndexOf(':')) {
            throw new IllegalArgumentException("Invalid resource id: " + value);
        }
        String namespace = separator <= 0 ? "minecraft" : value.substring(0, separator);
        String path = separator < 0 ? value : value.substring(separator + 1);
        if (!namespace.matches("[a-z0-9_.-]+")
                || !path.matches("[a-z0-9/._-]*")) {
            throw new IllegalArgumentException("Invalid resource id: " + value);
        }
        return namespace + ":" + path;
    }
}
