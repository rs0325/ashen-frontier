package io.github.rs0325.ashenfrontier.dev;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;

@Mod("ashen_frontier_dev_check")
public final class DevLoadCheckMod {
    public DevLoadCheckMod(IEventBus modEventBus) {
        modEventBus.addListener((RegisterGameTestsEvent event) -> event.register(AllModulesLoadGameTest.class));
    }
}
