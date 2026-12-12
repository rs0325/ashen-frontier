package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.food.FoodAging;
import io.github.rs0325.ashenfrontier.core.food.FoodHistoryQuery;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodStorage;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;
import java.util.OptionalDouble;

/**
 * 調理・乾燥・手挽き設備内の食品スロットに対する FoodAging 保管履歴と移送前確定の共通管理。
 * 移送元の携帯台帳は実移送時に consume し、設備内スタックへは台帳キーを保持しない。
 */
public final class StationFoodAging {
    public static final String PENDING_KEY = "intake.ashen_frontier.history_pending";
    private final FoodAging[] inputs;
    private final FoodAging[] outputs;

    public StationFoodAging(int inputSlots, int outputSlots) {
        this.inputs = new FoodAging[inputSlots];
        this.outputs = new FoodAging[outputSlots];
    }

    public boolean hasAny() {
        for (var a : inputs) if (a != null) return true;
        for (var a : outputs) if (a != null) return true;
        return false;
    }

    public long earliestThrough() {
        long min = Long.MAX_VALUE;
        for (var a : inputs) if (a != null) min = Math.min(min, a.through());
        for (var a : outputs) if (a != null) min = Math.min(min, a.through());
        return min;
    }

    /**
     * プレイヤー所持品から設備へ投入する前に腐敗履歴を確定する。
     * 携帯台帳登録済みの食品が未確定・履歴欠落なら拒否し、未登録食品の古い ROT も設備位置で補完せず拒否する。
     */
    public Optional<ItemStack> prepareIncoming(ServerPlayer player, ItemStack held, long now) {
        var rot = held.get(ItemProperties.ROT);
        if (rot == null) {
            return Optional.of(held.copy());
        }
        ItemStack evaluated = held;
        if (held.has(FoodProperties.STORAGE)) {
            var request = FoodHistoryQuery.request(player, held, now);
            if (request.value().isEmpty()) {
                player.displayClientMessage(Component.translatable(
                        "intake.ashen_frontier." + request.reason().orElse("rot_history")), true);
                return Optional.empty();
            }
            evaluated = request.value().get();
        } else if (rot.lastCalculatedAt() != now) {
            player.displayClientMessage(Component.translatable("intake.ashen_frontier.rot_history"), true);
            return Optional.empty();
        }
        ItemStack copy = evaluated.copy();
        copy.remove(FoodProperties.STORAGE);
        return Optional.of(copy);
    }

    /** プレイヤー所持品からの実移送が成立した後に呼び、携帯台帳の移出（サバイバル時のみ）と設備側 FoodAging 登録を行う。 */
    public void onInsertedInput(ServerPlayer player, ItemStack originalHeld, int movedCount, int slot, ItemStack storedStack) {
        if (movedCount > 0 && !player.isCreative() && originalHeld.has(FoodProperties.STORAGE)) {
            FoodStorage.consume(player.serverLevel(), originalHeld, movedCount);
        }
        if (slot >= 0 && slot < inputs.length) {
            var rot = storedStack.get(ItemProperties.ROT);
            inputs[slot] = rot != null ? new FoodAging(rot) : null;
        }
    }

    public void clearInput(int slot) {
        if (slot >= 0 && slot < inputs.length) inputs[slot] = null;
    }

    public void clearOutput(int slot) {
        if (slot >= 0 && slot < outputs.length) outputs[slot] = null;
    }

    /** 保管中の全食品スロットを固定位置の環境履歴で target まで進める。empty なら全スロット完了。 */
    public Optional<String> workAll(ServerLevel level, BlockPos position, long target) {
        Optional<String> pending = Optional.empty();
        for (var aging : inputs) {
            if (aging != null && aging.through() < target) {
                var res = aging.work(level, position, target);
                if (res.isPresent() && pending.isEmpty()) pending = res;
            }
        }
        for (var aging : outputs) {
            if (aging != null && aging.through() < target) {
                var res = aging.work(level, position, target);
                if (res.isPresent() && pending.isEmpty()) pending = res;
            }
        }
        return pending;
    }

    /**
     * 設備が取得した環境区間 sample を使って入力・出力スロットの FoodAging を進める。
     * 食品乾燥などで加工中の入力に局所温度がある場合は inputTempOverride を使用する。
     */
    /** 無人搬入で台帳キー除去済みの食品をスロットへ登録する。 */
    public void trackInput(int slot, ItemStack storedStack) {
        if (slot >= 0 && slot < inputs.length && inputs[slot] == null) {
            var rot = storedStack.get(ItemProperties.ROT);
            if (rot != null) inputs[slot] = new FoodAging(rot);
        }
    }

    public Optional<String> advanceSample(ServerLevel level, BlockPos position, EnvironmentSample sample,
                                          OptionalDouble inputTempOverride) {
        if (sample.endTick() <= sample.startTick()) return Optional.empty();
        Optional<String> pending = Optional.empty();
        EnvironmentSample inputSample = inputTempOverride.isPresent()
                ? new EnvironmentSample(sample.startTick(), sample.endTick(), sample.ticksPerDay(),
                        inputTempOverride.getAsDouble(), sample.pressurePa(), sample.relativeHumidity(),
                        sample.precipitationKgM2(), sample.solarJoulesM2(), sample.rainQuality(),
                        sample.covered(), sample.ventilated())
                : sample;
        for (var aging : inputs) {
            if (aging == null) continue;
            if (aging.through() < sample.startTick()) {
                var res = aging.work(level, position, sample.startTick());
                if (res.isPresent()) {
                    if (pending.isEmpty()) pending = res;
                    continue;
                }
            }
            if (aging.through() == sample.startTick()) {
                aging.add(inputSample);
            }
        }
        for (var aging : outputs) {
            if (aging == null) continue;
            if (aging.through() < sample.startTick()) {
                var res = aging.work(level, position, sample.startTick());
                if (res.isPresent()) {
                    if (pending.isEmpty()) pending = res;
                    continue;
                }
            }
            if (aging.through() == sample.startTick()) {
                aging.add(sample);
            }
        }
        return pending;
    }

    /**
     * 搬送・保管設備が食品を移送する直前に、移送元座標の環境履歴で ROT を now まで確定する。
     * ROT を持たない通常アイテムはそのまま返す。履歴欠落・未完了時は empty を返して移送を保留する。
     */
    public static Optional<ItemStack> finalizeTransferStack(ServerLevel level, BlockPos position, ItemStack stack, long now) {
        if (stack.isEmpty()) return Optional.of(ItemStack.EMPTY);
        var rot = stack.get(ItemProperties.ROT);
        if (rot == null) return Optional.of(stack);
        if (rot.lastCalculatedAt() > now) return Optional.empty();
        ItemStack copy = stack.copy();
        copy.remove(FoodProperties.STORAGE);
        if (rot.lastCalculatedAt() == now) return Optional.of(copy);
        var aging = new FoodAging(rot);
        if (aging.work(level, position, now).isPresent() || aging.through() != now) {
            return Optional.empty();
        }
        copy.set(ItemProperties.ROT, aging.finish(now));
        return Optional.of(copy);
    }

    /**
     * simulate=true 向けに状態を変更せず、指定入力スロットが target 時点で持つ見込みのスタックを返す。
     * 履歴欠落・未完了で実搬入が拒否される場合は empty を返す。
     */
    public Optional<ItemStack> previewInput(ServerLevel level, ProcessingStation station, BlockPos position, int slot, long target) {
        ItemStack current = station.input(slot);
        if (current.isEmpty() || slot < 0 || slot >= inputs.length) return Optional.of(current);
        var aging = inputs[slot];
        if (aging == null) return Optional.of(current);
        var clone = aging.copy();
        if (clone.through() < target && clone.work(level, position, target).isPresent()) {
            return Optional.empty();
        }
        if (clone.through() != target) return Optional.empty();
        ItemStack preview = current.copy();
        preview.set(ItemProperties.ROT, clone.finish(target));
        return Optional.of(preview);
    }

    /** 指定入力スロットの腐敗履歴を target まで確定し ProcessingStation へ反映する。empty なら完了。 */
    public Optional<String> finalizeInput(ServerLevel level, ProcessingStation station, BlockPos position, int slot, long target) {
        if (slot < 0 || slot >= inputs.length) return Optional.empty();
        var aging = inputs[slot];
        if (aging == null) return Optional.empty();
        if (aging.through() < target) {
            var res = aging.work(level, position, target);
            if (res.isPresent()) return res;
        }
        if (aging.through() != target) return Optional.of("intake.ashen_frontier.rot_history");
        station.updateInputRot(level, slot, aging.finish(target));
        return Optional.empty();
    }

    /** 指定出力スロットの腐敗履歴を target まで確定し ProcessingStation へ反映する。empty なら完了。 */
    public Optional<String> finalizeOutput(ServerLevel level, ProcessingStation station, BlockPos position, int slot, long target) {
        if (slot < 0 || slot >= outputs.length) return Optional.empty();
        var aging = outputs[slot];
        if (aging == null) return Optional.empty();
        if (aging.through() < target) {
            var res = aging.work(level, position, target);
            if (res.isPresent()) return res;
        }
        if (aging.through() != target) return Optional.of("intake.ashen_frontier.rot_history");
        station.updateOutputRot(level, slot, aging.finish(target));
        return Optional.empty();
    }

    /** 全スロットの腐敗履歴を target まで確定し ProcessingStation へ反映する。empty なら全スロット完了。 */
    public Optional<String> finalizeAll(ServerLevel level, ProcessingStation station, BlockPos position, long target) {
        Optional<String> pending = Optional.empty();
        for (int i = 0; i < inputs.length; i++) {
            var res = finalizeInput(level, station, position, i, target);
            if (res.isPresent() && pending.isEmpty()) pending = res;
        }
        for (int i = 0; i < outputs.length; i++) {
            var res = finalizeOutput(level, station, position, i, target);
            if (res.isPresent() && pending.isEmpty()) pending = res;
        }
        return pending;
    }

    /** 加工完了後にスロット状態と FoodAging を同期する。 */
    public void onFinished(ProcessingStation station) {
        int inputLimit = Math.min(inputs.length, station.inputSlots());
        for (int i = 0; i < inputLimit; i++) {
            if (station.input(i).isEmpty()) {
                inputs[i] = null;
            }
        }
        int outputLimit = Math.min(outputs.length, station.outputSlots());
        for (int i = 0; i < outputLimit; i++) {
            var out = station.output(i);
            if (out.isEmpty()) {
                outputs[i] = null;
            } else if (outputs[i] == null) {
                var rot = out.get(ItemProperties.ROT);
                if (rot != null) outputs[i] = new FoodAging(rot);
            }
        }
    }

    /**
     * 設備から取り出したアイテムをプレイヤーへ渡す。
     * Inventory.add は成功時にスタック数を0にするため、食品の FoodStorage.observe は add の前に実行する。
     * 余りがドロップされた場合は EntityJoinLevelEvent がプレイヤーから地上 ItemEntity へ自動移送する。
     */
    public static void giveToPlayer(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (stack.has(ItemProperties.ROT) && stack.has(FoodProperties.EVIDENCE)) {
            FoodStorage.observe(player.serverLevel(), player.getUUID(), player.blockPosition(), stack);
        }
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    public CompoundTag save() {
        var tag = new CompoundTag();
        for (int i = 0; i < inputs.length; i++) {
            if (inputs[i] != null) tag.put("in_" + i, inputs[i].save());
        }
        for (int i = 0; i < outputs.length; i++) {
            if (outputs[i] != null) tag.put("out_" + i, outputs[i].save());
        }
        return tag;
    }

    public void load(CompoundTag tag) {
        for (int i = 0; i < inputs.length; i++) {
            inputs[i] = tag.contains("in_" + i) ? FoodAging.load(tag.getCompound("in_" + i)) : null;
        }
        for (int i = 0; i < outputs.length; i++) {
            outputs[i] = tag.contains("out_" + i) ? FoodAging.load(tag.getCompound("out_" + i)) : null;
        }
    }
}
