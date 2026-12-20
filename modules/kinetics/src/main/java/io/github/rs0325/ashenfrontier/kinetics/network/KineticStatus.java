package io.github.rs0325.ashenfrontier.kinetics.network;

import java.util.Locale;

/** 回転動力網・設備の運転および停止理由。日英翻訳キーと1対1対応する。 */
public enum KineticStatus {
    RUNNING,
    IDLE,
    OVERLOADED,
    JAMMED,
    UNDERSPEED,
    FROZEN,
    DEPLETED,
    NO_FLOW,
    OBSTRUCTED,
    WORN_OUT;

    public String translationKey() {
        return "kinetics.ashen_frontier.status." + name().toLowerCase(Locale.ROOT);
    }
}
