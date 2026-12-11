package io.github.rs0325.ashenfrontier.fauna;

import io.github.rs0325.ashenfrontier.core.medical.InfectionContactEvent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;

@Mod(AshenFrontierFauna.MOD_ID)
public final class AshenFrontierFauna {
    public static final String MOD_ID = "ashen_frontier_fauna";

    static final ModConfigSpec SPEC;
    static final ModConfigSpec.BooleanValue SPAWN_INFECTED_FAUNA;
    static volatile Boolean spawnOverrideForTest;

    static {
        var builder = new ModConfigSpec.Builder();
        SPAWN_INFECTED_FAUNA = builder
                .comment("falseにすると序盤地域の感染動物（感染野犬・野生化ブタ）の自然出現を完全停止する。")
                .define("spawnInfectedFauna", true);
        SPEC = builder.build();
    }

    public AshenFrontierFauna(IEventBus bus, ModContainer container) {
        container.registerConfig(ModConfig.Type.SERVER, SPEC);
        FaunaContent.register(bus);
        NeoForge.EVENT_BUS.addListener(AshenFrontierFauna::onLivingDamage);
        NeoForge.EVENT_BUS.addListener(ContaminatedMeatEvents::onPickup);
        NeoForge.EVENT_BUS.addListener(FaunaSpawner::onServerTick);
    }

    public static boolean isSpawnEnabled() {
        Boolean override = spawnOverrideForTest;
        if (override != null) return override;
        return SPEC.isLoaded() ? SPAWN_INFECTED_FAUNA.get() : true;
    }

    /** GameTest用にspawnInfectedFauna設定を一時上書きし、closeで復元する。 */
    public static AutoCloseable overrideSpawnEnabledForTest(boolean enabled) {
        Boolean previous = spawnOverrideForTest;
        spawnOverrideForTest = enabled;
        return () -> spawnOverrideForTest = previous;
    }

    private static void onLivingDamage(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (!(event.getSource().getEntity() instanceof InfectedFaunaEntity)) return;
        double actualDamage = event.getNewDamage();
        if (actualDamage <= 0.0) return;
        InfectionContactEvent.animalBite(player, actualDamage, 0.0);
    }
}
