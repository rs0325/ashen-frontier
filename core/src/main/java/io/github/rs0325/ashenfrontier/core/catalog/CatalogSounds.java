package io.github.rs0325.ashenfrontier.core.catalog;

import net.minecraft.world.level.block.SoundType;

/** カタログの種別と素材系統からバニラSoundTypeを解決する。 */
public final class CatalogSounds {
    private CatalogSounds() {}

    public static SoundType soundType(NatureCatalog.Entry entry) {
        return switch (entry.kind()) {
            case "structure" -> switch (entry.material()) {
                case "glass" -> SoundType.GLASS;
                case "wood" -> SoundType.WOOD;
                case "steel", "corroded_steel", "shielding", "composite" -> SoundType.METAL;
                case "insulation" -> SoundType.WOOL;
                case "concrete", "reinforced_concrete", "brickwork", "firebrick", "chemical_tile", "asphalt" ->
                        SoundType.STONE;
                default -> throw new IllegalArgumentException("未対応の構成物素材系統: " + entry.id() + " (" + entry.material() + ")");
            };
            case "equipment" -> SoundType.METAL;
            case "rock", "ore", "coal" -> SoundType.STONE;
            case "soil", "sediment", "sediment_layer" -> SoundType.GRAVEL;
            case "falling_sediment" -> entry.material().equals("black_sand") ? SoundType.SAND : SoundType.GRAVEL;
            case "mud" -> SoundType.MUD;
            case "ice" -> SoundType.GLASS;
            case "natural" -> switch (entry.material()) {
                case "wood" -> SoundType.WOOD;
                case "stone", "flint" -> SoundType.STONE;
                case "fiber", "seed", "fungus", "plant" -> SoundType.GRASS;
                default -> throw new IllegalArgumentException("未対応の自然物素材系統: " + entry.id() + " (" + entry.material() + ")");
            };
            default -> throw new IllegalArgumentException("未対応のブロック種別: " + entry.id() + " (" + entry.kind() + ")");
        };
    }
}
