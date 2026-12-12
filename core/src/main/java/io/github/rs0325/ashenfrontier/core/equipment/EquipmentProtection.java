package io.github.rs0325.ashenfrontier.core.equipment;

import io.github.rs0325.ashenfrontier.core.ItemProperties;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 5部位（HEAD/CHEST/LEGS/FEET/HANDS）の有効防護値を集約した不変スナップショット（SI単位）。
 * 装備変更・HANDS着脱・摩耗段階境界通過・ログイン時および端末表示時のみ再計算し、毎tick走査を避ける。
 */
public record EquipmentProtection(
        double extraThermalResistanceM2KW,
        double extraVaporResistanceTerm,
        double rainReduction,
        double solarTransmittance,
        double dustReduction,
        double cutReduction,
        double fallReduction,
        double fallMaxReductionHp,
        double woundBarrier,
        double biteReduction,
        double handContactReduction
) {
    /** 常着ベースライン熱抵抗 1.00 clo [m^2*K/W]。 */
    public static final double BASE_THERMAL_RESISTANCE = EquipmentProfile.M2_K_W_PER_CLO;
    /** 睡眠寝具加算熱抵抗 +1.00 clo [m^2*K/W]。 */
    public static final double BED_THERMAL_RESISTANCE = EquipmentProfile.M2_K_W_PER_CLO;
    /** 寝具込み全身熱抵抗上限 3.50 clo [m^2*K/W]。 */
    public static final double MAX_TOTAL_THERMAL_RESISTANCE = 3.50 * EquipmentProfile.M2_K_W_PER_CLO;
    /** 常着・寝具の水蒸気透過指数。 */
    public static final double BASE_VAPOR_PERMEABILITY = 0.45;

    public static final double MAX_RAIN_REDUCTION = 0.85;
    public static final double MAX_DUST_REDUCTION = 0.90;
    public static final double MAX_CUT_REDUCTION = 0.45;
    public static final double MAX_WOUND_BARRIER = 0.50;
    public static final double MAX_BITE_REDUCTION = 0.45;

    public static final EquipmentProtection NONE = new EquipmentProtection(
            0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0
    );

    public enum Slot {
        HEAD, CHEST, LEGS, FEET, HANDS
    }

    /** Minecraft/DFU に依存せず単体テスト可能な1部位ぶんの防護仕様と摩耗係数。 */
    public record Piece(
            Slot slot,
            double thermalResistanceM2KW,
            double vaporPermeability,
            double rainReduction,
            double solarTransmittance,
            double dustReduction,
            double cutReduction,
            double fallReduction,
            double fallMaxReductionHp,
            double woundBarrier,
            double biteReduction,
            double handContactReduction,
            double wearFactor
    ) {
        public Piece {
            if (slot == null) throw new IllegalArgumentException("部位が必要です");
            if (!Double.isFinite(wearFactor) || wearFactor < 0.0 || wearFactor > 1.0) {
                throw new IllegalArgumentException("摩耗係数が不正です: " + wearFactor);
            }
            if (!Double.isFinite(vaporPermeability) || vaporPermeability <= 0.0 || vaporPermeability > BASE_VAPOR_PERMEABILITY) {
                throw new IllegalArgumentException("透湿指数が不正です: " + vaporPermeability);
            }
        }

        public static Piece fromProfile(EquipmentProfile p, double wearFactor) {
            Slot mapped = switch (p.slot()) {
                case HEAD -> Slot.HEAD;
                case CHEST -> Slot.CHEST;
                case LEGS -> Slot.LEGS;
                case FEET -> Slot.FEET;
                case HANDS -> Slot.HANDS;
            };
            return new Piece(
                    mapped, p.thermalResistanceM2KW(), p.vaporPermeability(), p.rainReduction(),
                    p.solarTransmittance(), p.dustReduction(), p.cutReduction(), p.fallReduction(),
                    p.fallMaxReductionHp(), p.woundBarrier(), p.biteReduction(), p.handContactReduction(),
                    wearFactor
            );
        }
    }

    public EquipmentProtection {
        if (!Double.isFinite(extraThermalResistanceM2KW + extraVaporResistanceTerm + rainReduction
                + solarTransmittance + dustReduction + cutReduction + fallReduction + fallMaxReductionHp
                + woundBarrier + biteReduction + handContactReduction)
                || extraThermalResistanceM2KW < 0.0 || extraVaporResistanceTerm < 0.0
                || rainReduction < 0.0 || rainReduction > MAX_RAIN_REDUCTION + 1e-12
                || solarTransmittance < 0.0 || solarTransmittance > 1.0
                || dustReduction < 0.0 || dustReduction > MAX_DUST_REDUCTION + 1e-12
                || cutReduction < 0.0 || cutReduction > MAX_CUT_REDUCTION + 1e-12
                || fallReduction < 0.0 || fallReduction > 1.0
                || fallMaxReductionHp < 0.0
                || woundBarrier < 0.0 || woundBarrier > MAX_WOUND_BARRIER + 1e-12
                || biteReduction < 0.0 || biteReduction > MAX_BITE_REDUCTION + 1e-12
                || handContactReduction < 0.0 || handContactReduction > 1.0) {
            throw new IllegalArgumentException("装備防護スナップショットの値が不正です");
        }
    }

    /** 純粋な5部位プロファイルと摩耗係数から集約防護値を計算する。 */
    public static EquipmentProtection fromPieces(List<Piece> pieces) {
        if (pieces.isEmpty()) return NONE;
        double thermal = 0.0;
        double vaporTerm = 0.0;
        double rain = 0.0;
        double solar = 1.0;
        double dust = 0.0;
        double cut = 0.0;
        double fall = 0.0;
        double fallMax = 0.0;
        double wound = 0.0;
        double bite = 0.0;
        double hand = 0.0;
        for (var piece : pieces) {
            double k = piece.wearFactor();
            if (k <= 0.0) continue;
            double dR = k * piece.thermalResistanceM2KW();
            thermal += dR;
            vaporTerm += dR / piece.vaporPermeability();
            rain += k * piece.rainReduction();
            cut += k * piece.cutReduction();
            wound += k * piece.woundBarrier();
            bite += k * piece.biteReduction();
            switch (piece.slot()) {
                case HEAD -> {
                    solar = EquipmentWear.effectiveSolarTransmittance(piece.solarTransmittance(), k);
                    dust = k * piece.dustReduction();
                }
                case FEET -> {
                    fall = k * piece.fallReduction();
                    fallMax = k * piece.fallMaxReductionHp();
                }
                case HANDS -> hand = k * piece.handContactReduction();
                case CHEST, LEGS -> {}
            }
        }
        return new EquipmentProtection(
                thermal,
                vaporTerm,
                Math.min(MAX_RAIN_REDUCTION, rain),
                solar,
                Math.min(MAX_DUST_REDUCTION, dust),
                Math.min(MAX_CUT_REDUCTION, cut),
                fall,
                fallMax,
                Math.min(MAX_WOUND_BARRIER, wound),
                Math.min(MAX_BITE_REDUCTION, bite),
                hand
        );
    }

    /** プレイヤーの現在5部位装備から集約防護値を計算する（イベント駆動時・端末描画時のみ呼ぶ）。 */
    public static EquipmentProtection fromPlayer(Player player) {
        var pieces = new ArrayList<Piece>(5);
        addSlotPiece(pieces, player.getItemBySlot(EquipmentSlot.HEAD), EquipmentProfile.Slot.HEAD);
        addSlotPiece(pieces, player.getItemBySlot(EquipmentSlot.CHEST), EquipmentProfile.Slot.CHEST);
        addSlotPiece(pieces, player.getItemBySlot(EquipmentSlot.LEGS), EquipmentProfile.Slot.LEGS);
        addSlotPiece(pieces, player.getItemBySlot(EquipmentSlot.FEET), EquipmentProfile.Slot.FEET);
        addSlotPiece(pieces, player.getData(HandEquipment.ATTACHMENT.get()), EquipmentProfile.Slot.HANDS);
        return fromPieces(pieces);
    }

    private static void addSlotPiece(List<Piece> pieces, ItemStack stack, EquipmentProfile.Slot expectedSlot) {
        var profile = EquipmentProfile.get(stack);
        if (profile.isEmpty() || profile.get().slot() != expectedSlot) return;
        double factor = EquipmentWear.factor(stack.get(ItemProperties.WEAR));
        pieces.add(Piece.fromProfile(profile.get(), factor));
    }

    /** 乾燥時の全身熱抵抗 R_cl,dry [m^2*K/W]（寝具込み上限 3.50 clo でクランプ）。 */
    public double dryThermalResistance(boolean sleeping) {
        double raw = BASE_THERMAL_RESISTANCE + extraThermalResistanceM2KW + (sleeping ? BED_THERMAL_RESISTANCE : 0.0);
        return Math.min(MAX_TOTAL_THERMAL_RESISTANCE, raw);
    }

    /** 乾燥時の全身合計断熱値 [clo]（常着 1.00 clo を含む）。 */
    public double totalClo(boolean sleeping) {
        return dryThermalResistance(sleeping) / BASE_THERMAL_RESISTANCE;
    }

    /** 熱抵抗重み付き直列和による合成水蒸気透過指数 i_m,eff ∈ (0, 0.45]。 */
    public double effectiveVaporPermeability(boolean sleeping) {
        double base = BASE_THERMAL_RESISTANCE + (sleeping ? BED_THERMAL_RESISTANCE : 0.0);
        double rawR = base + extraThermalResistanceM2KW;
        double vaporSum = base / BASE_VAPOR_PERMEABILITY + extraVaporResistanceTerm;
        return vaporSum <= 0.0 ? BASE_VAPOR_PERMEABILITY : rawR / vaporSum;
    }

    /** 直達日射遮蔽率（1 - s_solar）。 */
    public double solarReduction() {
        return Math.max(0.0, 1.0 - solarTransmittance);
    }

    /** 呼吸器粉じん・微粒子吸入の透過率 P_dust = 1 - η_dust。 */
    public double dustTransmittance() {
        return 1.0 - dustReduction;
    }

    /** 接触物理・近接裂傷ダメージの軽減後HP。 */
    public double applyCutReduction(double rawHp) {
        return rawHp * (1.0 - cutReduction);
    }

    /** 靴の軽落下衝撃軽減後のHP。 */
    public double applyFallReduction(double rawHp) {
        if (rawHp <= 0.0 || fallReduction <= 0.0 || fallMaxReductionHp <= 0.0) return rawHp;
        double reduced = Math.min(rawHp * fallReduction, fallMaxReductionHp);
        return Math.max(0.0, rawHp - reduced);
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        tag.putDouble("thermal", extraThermalResistanceM2KW);
        tag.putDouble("vapor", extraVaporResistanceTerm);
        tag.putDouble("rain", rainReduction);
        tag.putDouble("solar", solarTransmittance);
        tag.putDouble("dust", dustReduction);
        tag.putDouble("cut", cutReduction);
        tag.putDouble("fall", fallReduction);
        tag.putDouble("fall_max", fallMaxReductionHp);
        tag.putDouble("wound", woundBarrier);
        tag.putDouble("bite", biteReduction);
        tag.putDouble("hand", handContactReduction);
        return tag;
    }

    public static EquipmentProtection load(CompoundTag tag) {
        for (String key : new String[]{"thermal", "vapor", "rain", "solar", "dust", "cut", "fall", "fall_max", "wound", "bite", "hand"}) {
            if (!tag.contains(key, Tag.TAG_DOUBLE)) {
                throw new IllegalArgumentException("装備防護保存の必須項目がありません: " + key);
            }
        }
        return new EquipmentProtection(
                tag.getDouble("thermal"),
                tag.getDouble("vapor"),
                tag.getDouble("rain"),
                tag.getDouble("solar"),
                tag.getDouble("dust"),
                tag.getDouble("cut"),
                tag.getDouble("fall"),
                tag.getDouble("fall_max"),
                tag.getDouble("wound"),
                tag.getDouble("bite"),
                tag.getDouble("hand")
        );
    }
}
