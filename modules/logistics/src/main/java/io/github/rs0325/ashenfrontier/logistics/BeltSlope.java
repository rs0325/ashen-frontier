package io.github.rs0325.ashenfrontier.logistics;

import net.minecraft.util.StringRepresentable;

/** 織布ベルトコンベアの傾斜形状。 */
public enum BeltSlope implements StringRepresentable {
    FLAT("flat"),
    ASCENDING("ascending"),
    DESCENDING("descending");

    private final String serializedName;

    BeltSlope(String serializedName) {
        this.serializedName = serializedName;
    }

    @Override
    public String getSerializedName() {
        return serializedName;
    }

    public BeltSlope next() {
        return switch (this) {
            case FLAT -> ASCENDING;
            case ASCENDING -> DESCENDING;
            case DESCENDING -> FLAT;
        };
    }
}
