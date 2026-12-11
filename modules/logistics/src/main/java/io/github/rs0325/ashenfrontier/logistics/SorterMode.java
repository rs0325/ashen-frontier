package io.github.rs0325.ashenfrontier.logistics;

/** 機械式仕分け器の選別モード。未測定の純度・Bq・詳細NBT選別は持たない。 */
public enum SorterMode {
    SAMPLE("sample"),
    LIGHT_MASS("light_mass"),
    HEAVY_MASS("heavy_mass"),
    DRY_ONLY("dry_only");

    private final String id;

    SorterMode(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public String translationKey() {
        return "logistics.ashen_frontier.sorter.mode." + id;
    }

    public SorterMode next() {
        return switch (this) {
            case SAMPLE -> LIGHT_MASS;
            case LIGHT_MASS -> HEAVY_MASS;
            case HEAVY_MASS -> DRY_ONLY;
            case DRY_ONLY -> SAMPLE;
        };
    }

    public static SorterMode byId(String id) {
        for (SorterMode mode : values()) {
            if (mode.id.equals(id)) return mode;
        }
        return SAMPLE;
    }
}
