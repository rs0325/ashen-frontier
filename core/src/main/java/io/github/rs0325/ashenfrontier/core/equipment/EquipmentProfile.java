package io.github.rs0325.ashenfrontier.core.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import net.minecraft.core.registries.Registries;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.datamaps.DataMapType;
import net.neoforged.neoforge.registries.datamaps.RegisterDataMapTypesEvent;

import java.util.Locale;
import java.util.Optional;

/** 装備アイテムの部位・防護性能・摩耗上限・修理種別を表すデータマップ定義（内部はSI単位）。 */
public record EquipmentProfile(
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
        double initialWearMax,
        boolean gasRadiationWarning,
        RepairCategory repairCategory
) {
    /** ISO 9920 における 1 clo の熱抵抗 [m^2*K/W]。 */
    public static final double M2_K_W_PER_CLO = 0.155;

    public enum Slot implements StringRepresentable {
        HEAD(EquipmentSlot.HEAD),
        CHEST(EquipmentSlot.CHEST),
        LEGS(EquipmentSlot.LEGS),
        FEET(EquipmentSlot.FEET),
        HANDS(null);

        public static final Codec<Slot> CODEC = StringRepresentable.fromEnum(Slot::values);
        private final EquipmentSlot vanillaSlot;

        Slot(EquipmentSlot vanillaSlot) {
            this.vanillaSlot = vanillaSlot;
        }

        public Optional<EquipmentSlot> vanillaSlot() {
            return Optional.ofNullable(vanillaSlot);
        }

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public enum RepairCategory implements StringRepresentable {
        LIGHT,
        STANDARD,
        CARTRIDGE,
        NONE;

        public static final Codec<RepairCategory> CODEC = StringRepresentable.fromEnum(RepairCategory::values);

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    public static final Codec<EquipmentProfile> CODEC = RecordCodecBuilder.create(i -> i.group(
            Slot.CODEC.fieldOf("slot").forGetter(EquipmentProfile::slot),
            Codec.DOUBLE.optionalFieldOf("thermal_resistance_m2_k_w", 0.0).forGetter(EquipmentProfile::thermalResistanceM2KW),
            Codec.DOUBLE.optionalFieldOf("vapor_permeability", 0.45).forGetter(EquipmentProfile::vaporPermeability),
            Codec.DOUBLE.optionalFieldOf("rain_reduction", 0.0).forGetter(EquipmentProfile::rainReduction),
            Codec.DOUBLE.optionalFieldOf("solar_transmittance", 1.0).forGetter(EquipmentProfile::solarTransmittance),
            Codec.DOUBLE.optionalFieldOf("dust_reduction", 0.0).forGetter(EquipmentProfile::dustReduction),
            Codec.DOUBLE.optionalFieldOf("cut_reduction", 0.0).forGetter(EquipmentProfile::cutReduction),
            Codec.DOUBLE.optionalFieldOf("fall_reduction", 0.0).forGetter(EquipmentProfile::fallReduction),
            Codec.DOUBLE.optionalFieldOf("fall_max_reduction_hp", 0.0).forGetter(EquipmentProfile::fallMaxReductionHp),
            Codec.DOUBLE.optionalFieldOf("wound_barrier", 0.0).forGetter(EquipmentProfile::woundBarrier),
            Codec.DOUBLE.optionalFieldOf("bite_reduction", 0.0).forGetter(EquipmentProfile::biteReduction),
            Codec.DOUBLE.optionalFieldOf("hand_contact_reduction", 0.0).forGetter(EquipmentProfile::handContactReduction),
            Codec.DOUBLE.fieldOf("initial_wear_max").forGetter(EquipmentProfile::initialWearMax),
            Codec.BOOL.optionalFieldOf("gas_radiation_warning", false).forGetter(EquipmentProfile::gasRadiationWarning),
            RepairCategory.CODEC.optionalFieldOf("repair_category", RepairCategory.NONE).forGetter(EquipmentProfile::repairCategory)
    ).apply(i, EquipmentProfile::new));

    public static final DataMapType<Item, EquipmentProfile> TYPE = DataMapType.builder(
            AshenFrontierCore.id("equipment"), Registries.ITEM, CODEC).synced(CODEC, false).build();

    public EquipmentProfile {
        requireNonNegative(thermalResistanceM2KW, "thermal_resistance_m2_k_w");
        if (!Double.isFinite(vaporPermeability) || vaporPermeability <= 0.0 || vaporPermeability > 0.45) {
            throw new IllegalArgumentException("vapor_permeabilityは(0, 0.45]が必要です: " + vaporPermeability);
        }
        requireUnit(rainReduction, "rain_reduction");
        requireUnit(solarTransmittance, "solar_transmittance");
        requireUnit(dustReduction, "dust_reduction");
        requireUnit(cutReduction, "cut_reduction");
        requireUnit(fallReduction, "fall_reduction");
        requireNonNegative(fallMaxReductionHp, "fall_max_reduction_hp");
        requireUnit(woundBarrier, "wound_barrier");
        requireUnit(biteReduction, "bite_reduction");
        requireUnit(handContactReduction, "hand_contact_reduction");
        if (!Double.isFinite(initialWearMax) || initialWearMax < 1.0) {
            throw new IllegalArgumentException("initial_wear_maxは1以上が必要です: " + initialWearMax);
        }
    }

    public static void register(IEventBus modEventBus) {
        modEventBus.addListener((RegisterDataMapTypesEvent event) -> event.register(TYPE));
    }

    /** アイテムの装備プロファイルを返す。未定義のバニラ防具や他Mod品はempty（全防護値0）。 */
    public static Optional<EquipmentProfile> get(Item item) {
        return Optional.ofNullable(item.builtInRegistryHolder().getData(TYPE));
    }

    public static Optional<EquipmentProfile> get(ItemStack stack) {
        return stack.isEmpty() ? Optional.empty() : get(stack.getItem());
    }

    /** 断熱加算の公称 clo 値。 */
    public double clo() {
        return thermalResistanceM2KW / M2_K_W_PER_CLO;
    }

    private static void requireNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + "は有限の非負値が必要です: " + value);
        }
    }

    private static void requireUnit(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException(name + "は[0, 1]が必要です: " + value);
        }
    }
}
