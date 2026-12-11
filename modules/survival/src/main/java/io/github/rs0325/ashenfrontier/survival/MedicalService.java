package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.ItemPropertyMath;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.medical.MedicalUse;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;

/** 創傷洗浄・包帯処置・有限遺物医薬品のサーバー側32 tick使用境界。 */
final class MedicalService {
    private static final long WASH_WATER_MG = 250_000L;
    private static final Set<String> CLEAN_WATER_QUALITIES = Set.of("clean_water", "pure_water", "ultrapure_water");

    private enum Mode { WASH, BANDAGE, MEDICAL_SUPPLIES }

    private record Session(InteractionHand hand, ItemStack expected, Mode mode) {}

    private static final Map<ServerPlayer, Session> SESSIONS = new IdentityHashMap<>();

    private MedicalService() {}

    static void clear(ServerPlayer player) { SESSIONS.remove(player); }
    static void clear() { SESSIONS.clear(); }

    static void use(MedicalUse event) {
        var player = event.player();
        switch (event.action()) {
            case CANCEL -> {
                var session = SESSIONS.get(player);
                if (session != null && session.hand == event.hand()) {
                    SESSIONS.remove(player);
                    event.accept();
                }
            }
            case START -> {
                SESSIONS.remove(player);
                var runtime = AshenFrontierSurvival.ACTIVE.get(player);
                if (runtime == null || runtime.data.blocked()) {
                    message(player, "unavailable");
                    return;
                }
                var stack = player.getItemInHand(event.hand());
                var mode = classify(stack);
                if (mode == null) return;
                String denied = validate(player, runtime, stack, mode);
                if (denied != null) {
                    message(player, denied);
                    return;
                }
                SESSIONS.put(player, new Session(event.hand(), stack.copy(), mode));
                event.accept();
            }
            case FINISH -> {
                var session = SESSIONS.get(player);
                if (session == null || session.hand != event.hand()) return;
                SESSIONS.remove(player);
                event.markHandled();
                var runtime = AshenFrontierSurvival.ACTIVE.get(player);
                if (runtime == null || runtime.data.blocked()) return;
                var current = player.getItemInHand(event.hand());
                if (current.getCount() != session.expected.getCount()
                        || !ItemStack.isSameItemSameComponents(current, session.expected)) {
                    return;
                }
                String denied = validate(player, runtime, current, session.mode);
                if (denied != null) {
                    message(player, denied);
                    return;
                }
                if (session.mode == Mode.WASH) {
                    var remainder = current.copy();
                    ItemStack returned = ItemStack.EMPTY;
                    remainder.setCount(1);
                    double beforeKg = current.getOrDefault(RelicProperties.CONTENT_MASS, 0.0);
                    long afterMg = Math.max(0L, WaterMass.fromKg(beforeKg) - WASH_WATER_MG);
                    double afterKg = WaterMass.toKg(afterMg);
                    remainder.set(RelicProperties.CONTENT_MASS, afterKg);
                    var radiation = current.get(ItemProperties.RADIOACTIVITY);
                    if (radiation != null && beforeKg > 0) {
                        double ratio = afterKg / beforeKg;
                        double exact = radiation.becquerels() * ratio;
                        double stored = ItemPropertyMath.roundDown(exact, ItemProperties.ACTIVITY_STEP_BQ);
                        remainder.set(ItemProperties.RADIOACTIVITY,
                                new ItemProperties.Radioactivity(radiation.nuclide(), stored, radiation.gameTime()));
                        remainder.set(FoodProperties.ACTIVITY_UNCERTAINTY,
                                current.getOrDefault(FoodProperties.ACTIVITY_UNCERTAINTY, ItemProperties.ACTIVITY_STEP_BQ) * ratio + exact - stored);
                    }
                    if (current.getCount() > 1) {
                        returned = remainder;
                        remainder = current.copy();
                        remainder.shrink(1);
                        if (!roomFor(player, returned)) {
                            message(player, "return_full");
                            return;
                        }
                    }
                    runtime.treatWash();
                    player.setItemInHand(event.hand(), remainder);
                    if (!returned.isEmpty() && !player.getInventory().add(returned)) {
                        throw new IllegalStateException("確認済みの返却先が変わりました");
                    }
                    player.getInventory().setChanged();
                    if (current.has(ItemProperties.RADIOACTIVITY)) ExposureSources.changedSource(player);
                    message(player, "washed");
                } else {
                    var remainder = current.copy();
                    remainder.shrink(1);
                    if (session.mode == Mode.BANDAGE) {
                        runtime.treatBandage();
                        message(player, "bandaged");
                    } else {
                        runtime.treatMedicalSupplies();
                        message(player, "medical_supplies_used");
                    }
                    player.setItemInHand(event.hand(), remainder);
                    player.getInventory().setChanged();
                }
                event.accept();
            }
        }
    }

    private static Mode classify(ItemStack stack) {
        if (stack.isEmpty()) return null;
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        return switch (id) {
            case "ashen_frontier:sealed_water_container", "ashen_frontier:ceramic_pot" -> Mode.WASH;
            case "ashen_frontier:bandage" -> Mode.BANDAGE;
            case "ashen_frontier:medical_supplies" -> Mode.MEDICAL_SUPPLIES;
            default -> null;
        };
    }

    private static String validate(ServerPlayer player, SurvivalRuntime runtime, ItemStack stack, Mode mode) {
        return switch (mode) {
            case WASH -> {
                if (!runtime.data.infection.needsWoundCare(runtime.data.body.injury)
                        && !hasPendingWoundOrContact(runtime.data, true)) {
                    yield "no_wound";
                }
                double mass = stack.getOrDefault(RelicProperties.CONTENT_MASS, 0.0);
                if (!Double.isFinite(mass) || WaterMass.fromKg(mass) < WASH_WATER_MG) {
                    yield "insufficient_water";
                }
                var qualityId = stack.get(NatureProperties.QUALITY);
                if (qualityId == null || !qualityId.getNamespace().equals("ashen_frontier")
                        || !CLEAN_WATER_QUALITIES.contains(qualityId.getPath())) {
                    yield "water_not_clean";
                }
                if (Boolean.TRUE.equals(stack.get(NatureProperties.CONCENTRATED_RESIDUE))) {
                    yield "water_not_clean";
                }
                var evidence = stack.get(FoodProperties.EVIDENCE);
                if (evidence != null && (evidence.profile().equals("concentrated_residue")
                        || evidence.origin().state() == FoodOrigin.State.INVALIDATED)) {
                    yield "water_not_clean";
                }
                var cont = stack.get(ItemProperties.CONTAMINATION);
                if (cont != null && cont.amounts().values().stream().anyMatch(v -> v > 0)) {
                    yield "water_not_clean";
                }
                yield null;
            }
            case BANDAGE -> (runtime.data.infection.canBandage(runtime.data.body.injury)
                    || hasPendingWoundOrContact(runtime.data, false)) ? null : "no_wound";
            case MEDICAL_SUPPLIES -> (runtime.data.infection.hasActiveInfection()
                    || runtime.data.infection.canBandage(runtime.data.body.injury)
                    || hasPendingWoundOrContact(runtime.data, false)) ? null : "no_indication";
        };
    }

    private static boolean hasPendingWoundOrContact(PhysiologyData data, boolean requireSevere) {
        for (var frame : data.frames) {
            if (frame.kind == PhysiologyData.Kind.HIT && (requireSevere ? frame.a >= 2.0 : frame.a > 0)) return true;
            if (frame.kind == PhysiologyData.Kind.INFECTION_CONTACT
                    && (frame.generation == Infection.Type.WOUND.ordinal()
                    || frame.generation == Infection.Type.ZOONOTIC.ordinal())) return true;
        }
        return false;
    }

    private static boolean roomFor(ServerPlayer player, ItemStack returned) {
        for (var stack : player.getInventory().items) {
            if (stack.isEmpty() || ItemStack.isSameItemSameComponents(stack, returned)
                    && stack.getCount() < stack.getMaxStackSize()) return true;
        }
        return false;
    }

    private static void message(ServerPlayer player, String key) {
        player.displayClientMessage(Component.translatable("medical.ashen_frontier." + key), true);
    }
}
