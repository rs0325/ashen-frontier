package io.github.rs0325.ashenfrontier.agriculture;

import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodOrigin;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.recipe.WaterMass;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/** 水容器（単体およびスタック）からの安全な定量抽出と保全区予算補給を共通化するヘルパー。 */
final class WaterHelper {
    private WaterHelper() {}

    static boolean isWaterContainer(ItemStack stack) {
        if (!stack.has(RelicProperties.CONTENT_MASS.get())) return false;
        if (stack.has(RelicProperties.REAGENT.get())) return false;
        var quality = stack.get(NatureProperties.QUALITY.get());
        if (quality == null) {
            var path = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
            return path.equals("ceramic_pot") || path.equals("sealed_water_container");
        }
        var qPath = quality.getPath();
        return NatureContent.fluids().containsKey(qPath) && !qPath.contains("oil");
    }

    static boolean isProhibitedContainer(ItemStack stack) {
        var qualityId = stack.get(NatureProperties.QUALITY.get());
        var origin = stack.get(FoodProperties.ORIGIN);
        boolean concentrated = Boolean.TRUE.equals(stack.get(NatureProperties.CONCENTRATED_RESIDUE.get()));
        return concentrated || (qualityId != null && AgricultureOriginHelper.isProhibitedWater(qualityId.getPath(), origin));
    }

    /**
     * 容器から最大 requestedKg を取り出す。スタック(count > 1)の場合は1本だけ分離して減算し、
     * 残り本数の水量を消失させない。インベントリに分離先がない場合は0を返し消費しない。
     */
    static double takeFromContainer(ServerPlayer player, InteractionHand hand, double requestedKg) {
        var held = player.getItemInHand(hand);
        if (!isWaterContainer(held) || requestedKg <= 0) return 0.0;
        double mass = held.getOrDefault(RelicProperties.CONTENT_MASS.get(), 0.0);
        long availMg = WaterMass.fromKg(mass);
        long moveMg = Math.min(WaterMass.fromKg(requestedKg), availMg);
        if (moveMg <= 0) return 0.0;

        long remainMg = availMg - moveMg;
        if (held.getCount() == 1) {
            applyRemaining(held, remainMg);
            player.getInventory().setChanged();
            return WaterMass.toKg(moveMg);
        }

        // count > 1: 1本だけ分離して残量を書き換え、空きスロットまたは同一スタックへ収める
        var single = held.copyWithCount(1);
        applyRemaining(single, remainMg);
        if (!hasRoomFor(player, single)) {
            player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.single_container_only"), true);
            return 0.0;
        }
        held.shrink(1);
        if (!player.getInventory().add(single)) {
            throw new IllegalStateException("確認済みの容器返却先が不足しました");
        }
        player.getInventory().setChanged();
        return WaterMass.toKg(moveMg);
    }

    private static void applyRemaining(ItemStack stack, long remainMg) {
        stack.set(RelicProperties.CONTENT_MASS.get(), WaterMass.toKg(remainMg));
        if (remainMg == 0) {
            stack.remove(NatureProperties.QUALITY.get());
            stack.remove(FoodProperties.ORIGIN);
            stack.remove(FoodProperties.EVIDENCE);
            stack.remove(NatureProperties.CONCENTRATED_RESIDUE.get());
        }
    }

    private static boolean hasRoomFor(ServerPlayer player, ItemStack stack) {
        for (var slot : player.getInventory().items) {
            if (slot.isEmpty()) return true;
            if (ItemStack.isSameItemSameComponents(slot, stack) && slot.getCount() < slot.getMaxStackSize()) return true;
        }
        return false;
    }

    /** 保全区の母株・母菌床に対する水・堆肥の予算補給を共通処理する。消費しなかった場合はempty。 */
    static Optional<SanctuaryModel.State> tryRefillSanctuary(ServerPlayer player, InteractionHand hand,
                                                             SanctuaryModel.State current) {
        var held = player.getItemInHand(hand);
        if (isWaterContainer(held)) {
            if (isProhibitedContainer(held)) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.water_prohibited"), true);
                return Optional.of(current);
            }
            double need = Math.max(0.0, SanctuaryModel.MAX_WATER_BUDGET_KG - current.waterBudgetKg());
            double move = takeFromContainer(player, hand, Math.min(0.5, need));
            if (move > 0) {
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.sanctuary_watered"), true);
                return Optional.of(SanctuaryModel.addWater(current, move));
            }
            return Optional.of(current);
        }
        if (held.is(AgricultureContent.item("compost"))) {
            if (current.nutrientBudget() < SanctuaryModel.MAX_NUTRIENT_BUDGET - 1e-9) {
                held.shrink(1);
                player.displayClientMessage(Component.translatable("agriculture.ashen_frontier.sanctuary_fertilized"), true);
                return Optional.of(SanctuaryModel.addNutrient(current, 1.0));
            }
            return Optional.of(current);
        }
        return Optional.empty();
    }
}
