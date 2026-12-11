package io.github.rs0325.ashenfrontier.kinetics;

/**
 * Issue #249で登録する回転動力ブロック10種のSI単位物理仕様（正本4.1節）。
 */
public enum KineticPartType {
    HAND_CRANK("hand_crank", 300.0, 16.0, 0.10, 0.0, false, false, "t1/rotary_fundamentals"),
    WOODEN_SHAFT("wooden_shaft", 300.0, 16.0, 0.15, 0.0, false, false, null),
    WOODEN_BEARING_BLOCK("wooden_bearing_block", 400.0, 16.0, 1.80, 0.60, true, false, "t1/rotary_fundamentals"),
    SALVAGED_BEARING_BLOCK("salvaged_bearing_block", 1500.0, 60.0, 0.10, 0.10, true, false, "t1/rotary_fundamentals"),
    SMALL_WOODEN_GEAR("small_wooden_gear", 300.0, 16.0, 0.20, 0.20, false, false, "t1/rotary_fundamentals"),
    LARGE_WOODEN_GEAR("large_wooden_gear", 500.0, 10.0, 0.30, 0.30, false, false, "t1/rotary_fundamentals"),
    WOODEN_GEARBOX("wooden_gearbox", 300.0, 16.0, 1.50, 1.50, true, true, "t1/power_transmission"),
    SALVAGED_GEARBOX("salvaged_gearbox", 1200.0, 50.0, 0.35, 0.35, true, true, "t1/power_transmission"),
    WOODEN_PULLEY("wooden_pulley", 300.0, 16.0, 0.40, 0.40, false, false, "t1/power_transmission"),
    WOODEN_CLUTCH("wooden_clutch", 300.0, 16.0, 0.30, 0.30, true, false, "t1/rotary_fundamentals");

    public static final double HAND_CRANK_STALL_NM = 32.0;
    public static final double HAND_CRANK_MAX_OMEGA = 10.0;
    public static final double GEAR_MESH_FRICTION_NM = 1.0;
    public static final double PULLEY_SLIP_TORQUE_NM = 180.0;

    private final String id;
    private final double ratedTorqueNm;
    private final double ratedOmegaRadS;
    private final double dryFrictionNm;
    private final double oiledFrictionNm;
    private final boolean fullBlock;
    private final boolean gearbox;
    private final String requiredResearch;

    KineticPartType(String id, double ratedTorqueNm, double ratedOmegaRadS,
                    double dryFrictionNm, double oiledFrictionNm, boolean fullBlock, boolean gearbox,
                    String requiredResearch) {
        this.id = id;
        this.ratedTorqueNm = ratedTorqueNm;
        this.ratedOmegaRadS = ratedOmegaRadS;
        this.dryFrictionNm = dryFrictionNm;
        this.oiledFrictionNm = oiledFrictionNm;
        this.fullBlock = fullBlock;
        this.gearbox = gearbox;
        this.requiredResearch = requiredResearch;
    }

    public String id() { return id; }
    public double ratedTorqueNm() { return ratedTorqueNm; }
    public double ratedOmegaRadS() { return ratedOmegaRadS; }
    public double dryFrictionNm() { return dryFrictionNm; }
    public double oiledFrictionNm() { return oiledFrictionNm; }
    public boolean fullBlock() { return fullBlock; }
    public boolean isGearbox() { return gearbox; }
    public boolean isGear() { return this == SMALL_WOODEN_GEAR || this == LARGE_WOODEN_GEAR; }
    public String requiredResearch() { return requiredResearch; }
}
