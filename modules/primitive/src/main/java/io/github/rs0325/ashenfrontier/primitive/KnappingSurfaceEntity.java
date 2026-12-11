package io.github.rs0325.ashenfrontier.primitive;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentRetention;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.recipe.WaterTank;
import io.github.rs0325.ashenfrontier.core.water.WaterTankOwner;
import io.github.rs0325.ashenfrontier.core.water.WaterTransfers;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BiConsumer;

/**
 * 台石の操作アダプタ。入力・工具・全出力・進捗の正本はProcessingStation。
 * 原料4スロット、工具1個、出力5スロット。成形水は共通の槽へ容器から実移送する。
 * 所持品から実際に移した物だけを、サーバーの操作内で共通基盤へ渡す。
 */
public final class KnappingSurfaceEntity extends BlockEntity implements WaterTankOwner {
    private static final ResourceLocation FACILITY = AshenFrontierCore.id("knapping_surface");
    private static final List<BiConsumer<ServerPlayer, ItemStack>> FINISH_LISTENERS = new CopyOnWriteArrayList<>();
    private ProcessingStation station = new ProcessingStation(4, 5, 4);
    private final StationFoodAging foodAging = new StationFoodAging(4, 5);
    private ResourceLocation selected = AshenFrontierCore.id("primitive/chopper");
    private UUID worker;
    private UUID foodOwner = UUID.randomUUID();
    private long foodLeaseGen, foodLeaseFrom;
    private boolean foodLeaseActive;
    private BlockPos foodLeasePos;

    public KnappingSurfaceEntity(BlockPos pos, BlockState state) { super(PrimitiveContent.SURFACE_ENTITY.get(), pos, state); }

    /** 台石加工完了時の通知リスナーを登録する。他モジュールが逆依存なしに研究報告等を行える。 */
    public static void addFinishListener(BiConsumer<ServerPlayer, ItemStack> listener) {
        FINISH_LISTENERS.add(listener);
    }

    ProcessingStation station() { return station; }
    @Override
    public WaterTank waterTank() { return station.water(); }
    boolean storesWater() { return station.water().contents().massKg() > 0; }

    /** ブロックの右クリックを処理する。上面のShift操作は選択、側面は回収。作業中のShift操作は取消。 */
    public void interact(ServerPlayer player, InteractionHand hand, Direction face) {
        if (worker != null && !worker.equals(player.getUUID()) && station.active()) {
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.busy"));
            return;
        }
        ItemStack held = player.getItemInHand(hand);
        if (held.isEmpty() && player.isShiftKeyDown()) {
            if (station.active()) {
                station.cancel(player);
                worker = null;
            } else if (face != Direction.UP) {
                withdraw(player);
            } else {
                var choices = recipes();
                int current = -1;
                for (int i = 0; i < choices.size(); i++) if (choices.get(i).id().equals(selected)) current = i;
                if (!choices.isEmpty()) selected = choices.get((current + 1) % choices.size()).id();
            }
            describe(player);
        } else if ((held.is(RelicContent.item("sealed_water_container")) || held.is(PrimitiveContent.item("ceramic_pot"))) && !station.active()) {
            if (player.isShiftKeyDown() && held.is(PrimitiveContent.item("ceramic_pot"))) {
                player.sendSystemMessage(WaterTransfers.tankToContainer(player, hand, this, 4).message());
            } else player.sendSystemMessage(WaterTransfers.containerToTank(player, hand, this, player.isShiftKeyDown() ? 4 : 1).message());
        } else if (!held.isEmpty() && !station.active()) {
            if (held.is(RelicContent.item("stone_hammer")) || held.is(PrimitiveContent.item("stone_flake"))
                    || held.is(PrimitiveContent.item("biface")) || held.is(PrimitiveContent.item("stone_adze"))
                    || held.is(PrimitiveContent.item("hafted_axe"))) {
                give(player, station.tool());
                ItemStack moved = player.isCreative() ? held.copyWithCount(1) : held.split(1);
                if (!moved.has(ItemProperties.WEAR)) moved.set(ItemProperties.WEAR, ItemProperties.Wear.of(0, 64));
                station.setTool(player, moved);
            } else {
                long now = level.getGameTime();
                var prepared = foodAging.prepareIncoming(player, held, now);
                if (prepared.isEmpty()) {
                    setChanged();
                    return;
                }
                ItemStack incoming = prepared.get();
                for (int slot = 0; slot < station.inputSlots(); slot++) {
                    var pending = foodAging.finalizeInput((ServerLevel) level, station, worldPosition, slot, now);
                    if (pending.isPresent()) {
                        handleFoodPending(player, pending.get());
                        setChanged();
                        return;
                    }
                    ItemStack input = station.input(slot);
                    if (!input.isEmpty() && !ItemStack.isSameItemSameComponents(input, incoming)) continue;
                    int count = Math.min(player.isShiftKeyDown() ? held.getCount() : 1, incoming.getMaxStackSize() - input.getCount());
                    if (count <= 0) continue;
                    if (input.isEmpty()) input = incoming.copyWithCount(count); else input.grow(count);
                    station.setInput(player, slot, input);
                    foodAging.onInsertedInput(player, held, count, slot, input);
                    if (!player.isCreative()) held.shrink(count);
                    if (foodAging.hasAny()) retainFoodEnvironment((ServerLevel) level, now);
                    break;
                }
            }
            describe(player);
        } else if (held.isEmpty()) {
            boolean hasOutput = false;
            for (int i = 0; i < station.outputSlots(); i++) {
                if (!station.output(i).isEmpty()) { hasOutput = true; break; }
            }
            if (hasOutput) {
                long now = level.getGameTime();
                for (int i = 0; i < station.outputSlots(); i++) {
                    if (station.output(i).isEmpty()) continue;
                    var pending = foodAging.finalizeOutput((ServerLevel) level, station, worldPosition, i, now);
                    if (pending.isPresent()) {
                        handleFoodPending(player, pending.get());
                        continue;
                    }
                    ItemStack taken = station.takeOutput(player, i, 64);
                    if (station.output(i).isEmpty()) foodAging.clearOutput(i);
                    StationFoodAging.giveToPlayer(player, taken);
                }
                if (!foodAging.hasAny()) releaseFoodEnvironment((ServerLevel) level, now);
            } else if (station.active() || station.start(player, selected, FACILITY, Optional.empty())) {
                if (worker == null) {
                    station.advance(player, FACILITY, Optional.empty(), 0);
                    worker = player.getUUID();
                    level.scheduleTick(worldPosition, getBlockState().getBlock(), 20);
                }
            }
            describe(player);
        }
        setChanged();
    }

    private void handleFoodPending(ServerPlayer player, String reason) {
        player.displayClientMessage(Component.translatable(reason), true);
        if (StationFoodAging.PENDING_KEY.equals(reason) && level != null) {
            level.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
        }
    }

    /** 稼働中のscheduled tickから呼ぶ。離脱・退出時は未評価区間を進めず、再操作待ちにする。 */
    public void work() {
        if (!(level instanceof ServerLevel serverLevel)) return;
        long now = serverLevel.getGameTime();
        if (!station.active() || worker == null) {
            if (foodAging.hasAny()) {
                var pending = foodAging.workAll(serverLevel, worldPosition, now);
                commitFoodEnvironment(serverLevel, Math.min(now, foodAging.earliestThrough()));
                if (pending.filter(StationFoodAging.PENDING_KEY::equals).isPresent()) {
                    level.scheduleTick(worldPosition, getBlockState().getBlock(), 1);
                }
                setChanged();
            }
            return;
        }
        var player = level.getPlayerByUUID(worker);
        if (!(player instanceof ServerPlayer serverPlayer) || !player.isAlive()
                || player.distanceToSqr(worldPosition.getCenter()) > 16) {
            station = ProcessingStation.load(station.save(level.registryAccess()), level.registryAccess(), 4, 5);
            worker = null;
        } else {
            station.advance(serverPlayer, FACILITY, Optional.empty(), 0);
            var foodPending = foodAging.hasAny() ? foodAging.finalizeAll(serverLevel, station, worldPosition, now) : Optional.<String>empty();
            if (foodPending.isEmpty() && station.finish(serverPlayer, FACILITY, Optional.empty())) {
                foodAging.onFinished(station);
                if (foodAging.hasAny()) {
                    retainFoodEnvironment(serverLevel, now);
                    commitFoodEnvironment(serverLevel, Math.min(now, foodAging.earliestThrough()));
                } else {
                    releaseFoodEnvironment(serverLevel, now);
                }
                ItemStack primaryOutput = level.getRecipeManager().byKey(selected)
                        .filter(h -> h.value() instanceof CommonRecipe)
                        .map(h -> (CommonRecipe) h.value())
                        .filter(r -> !r.outputs().isEmpty())
                        .map(r -> r.outputs().getFirst().copy())
                        .orElseGet(() -> station.output(0));
                String output = BuiltInRegistries.ITEM.getKey(primaryOutput.getItem()).getPath();
                ResearchManager.report(serverPlayer, AshenFrontierCore.id("primitive_crafting"), output);
                ResearchManager.report(serverPlayer, AshenFrontierCore.id("kinetics_crafting"), output);
                for (var listener : FINISH_LISTENERS) listener.accept(serverPlayer, primaryOutput.copy());
                worker = null;
                serverPlayer.sendSystemMessage(Component.translatable("primitive.ashen_frontier.finished"));
            } else if (station.active()) {
                level.scheduleTick(worldPosition, getBlockState().getBlock(),
                        foodPending.filter(StationFoodAging.PENDING_KEY::equals).isPresent() ? 1 : 20);
            } else {
                worker = null;
            }
        }
        setChanged();
    }

    private List<RecipeHolder<CommonRecipe>> recipes() {
        return level.getRecipeManager().getRecipes().stream()
                .filter(h -> h.value() instanceof CommonRecipe r && r.conditions().facility().filter(FACILITY::equals).isPresent()
                        && (r.typeId().equals(AshenFrontierCore.id("knapping"))
                                || r.typeId().equals(AshenFrontierCore.id("fiberworking"))
                                || r.typeId().equals(AshenFrontierCore.id("food_preparation"))))
                .map(h -> new RecipeHolder<>(h.id(), (CommonRecipe) h.value())).sorted(Comparator.comparing(h -> h.id().toString())).toList();
    }

    private void describe(ServerPlayer player) {
        player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.controls"));
        var water = station.water().contents();
        player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.stored_water", water.massKg(),
                water.quality().<Component>map(q -> Component.translatable("fluid_type." + q.getNamespace() + "." + q.getPath()))
                        .orElseGet(() -> Component.literal("-"))));

        recipes().stream().filter(h -> h.id().equals(selected)).findFirst().ifPresent(holder -> {
            var recipe = holder.value();
            player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.selected", recipe.outputs().getFirst().getHoverName()));
            var output = recipe.outputs().getFirst();
            if (output.has(PotteryProperties.FORM)) player.sendSystemMessage(Component.translatable(
                    "tooltip.ashen_frontier.pottery_form",
                    Component.translatable("pottery_form.ashen_frontier." + output.get(PotteryProperties.FORM))));
            recipe.inputs().forEach(input -> player.sendSystemMessage(Component.translatable("primitive.ashen_frontier.input", input.getItems()[0].getHoverName())));
            recipe.serverDisplayLines(player).forEach(player::sendSystemMessage);
        });
        player.sendSystemMessage(Component.translatable(station.active() ? "primitive.ashen_frontier.working" : "primitive.ashen_frontier.ready"));
    }

    private void withdraw(ServerPlayer player) {
        long now = level.getGameTime();
        var pending = foodAging.finalizeAll((ServerLevel) level, station, worldPosition, now);
        if (pending.isPresent()) {
            handleFoodPending(player, pending.get());
            return;
        }
        for (int i = 0; i < station.inputSlots(); i++) {
            ItemStack in = station.input(i);
            StationFoodAging.giveToPlayer(player, in);
            station.setInput(player, i, ItemStack.EMPTY);
            foodAging.clearInput(i);
        }
        give(player, station.tool());
        station.setTool(player, ItemStack.EMPTY);
        for (int i = 0; i < station.outputSlots(); i++) {
            ItemStack out = station.takeOutput(player, i, 64);
            if (station.output(i).isEmpty()) foodAging.clearOutput(i);
            StationFoodAging.giveToPlayer(player, out);
        }
        if (!foodAging.hasAny()) releaseFoodEnvironment((ServerLevel) level, now);
    }

    private static void give(ServerPlayer player, ItemStack stack) {
        if (!stack.isEmpty() && !player.getInventory().add(stack)) player.drop(stack, false);
    }

    /** 破壊時だけ所有物をドロップする。設備自体の回収は通常のlootへ委ねる。 */
    public void dropContents() {
        if (level.isClientSide) return;
        ServerLevel serverLevel = (ServerLevel) level;
        long now = serverLevel.getGameTime();
        for (int i = 0; i < 64 && foodAging.hasAny(); i++) {
            var pending = foodAging.finalizeAll(serverLevel, station, worldPosition, now);
            if (pending.isEmpty() || !StationFoodAging.PENDING_KEY.equals(pending.get())) break;
        }
        if (storesWater()) {
            // 水入り台石アイテム化時は食品だけを確定ドロップして C06 保持を解放し、再設置時のリーク・別座標RETAINを防ぐ
            if (foodAging.hasAny()) {
                for (int i = 0; i < station.inputSlots(); i++) {
                    ItemStack in = station.input(i);
                    if (in.has(ItemProperties.ROT)) {
                        Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, in);
                        station.clearInput(serverLevel, i);
                        foodAging.clearInput(i);
                    }
                }
                for (int i = 0; i < station.outputSlots(); i++) {
                    ItemStack out = station.output(i);
                    if (out.has(ItemProperties.ROT)) {
                        Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, out);
                        station.clearOutput(serverLevel, i);
                        foodAging.clearOutput(i);
                    }
                }
                releaseFoodEnvironment(serverLevel, now);
            }
            var stack = new ItemStack(getBlockState().getBlock());
            saveToItem(stack, level.registryAccess());
            Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, stack);
            return;
        }
        var contents = new ArrayList<ItemStack>();
        for (int i = 0; i < station.inputSlots(); i++) contents.add(station.input(i));
        contents.add(station.tool());
        for (int i = 0; i < station.outputSlots(); i++) contents.add(station.output(i));
        for (ItemStack stack : contents) {
            Containers.dropItemStack(level, worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, stack);
        }
        releaseFoodEnvironment(serverLevel, now);
    }

    private void retainFoodEnvironment(ServerLevel server, long now) {
        if (foodLeaseActive) return;
        foodLeaseGen++;
        foodLeaseFrom = now;
        foodLeasePos = worldPosition.immutable();
        foodLeaseActive = true;
        EnvironmentRetention.request(server, foodOwner, foodLeaseGen, foodLeasePos.above(),
                foodLeaseFrom, now, 0, EnvironmentRetention.Action.RETAIN);
    }

    private void commitFoodEnvironment(ServerLevel server, long through) {
        if (!foodLeaseActive || foodLeasePos == null) return;
        EnvironmentRetention.request(server, foodOwner, foodLeaseGen, foodLeasePos.above(),
                foodLeaseFrom, through, 0, EnvironmentRetention.Action.COMMIT);
    }

    private void releaseFoodEnvironment(ServerLevel server, long until) {
        if (!foodLeaseActive || foodLeasePos == null) return;
        EnvironmentRetention.request(server, foodOwner, foodLeaseGen, foodLeasePos.above(),
                foodLeaseFrom, until, 0, EnvironmentRetention.Action.END);
        EnvironmentRetention.request(server, foodOwner, foodLeaseGen, foodLeasePos.above(),
                foodLeaseFrom, until, 0, EnvironmentRetention.Action.COMMIT);
        EnvironmentRetention.request(server, foodOwner, foodLeaseGen, foodLeasePos.above(),
                foodLeaseFrom, until, 0, EnvironmentRetention.Action.RELEASE);
        foodLeaseActive = false;
        foodLeasePos = null;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel server && foodLeaseActive && foodAging.hasAny()
                && foodLeasePos != null && foodLeasePos.equals(worldPosition)) {
            EnvironmentRetention.request(server, foodOwner, foodLeaseGen, foodLeasePos.above(),
                    foodLeaseFrom, server.getGameTime(), 0, EnvironmentRetention.Action.RETAIN);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("processing", station.save(registries));
        tag.put("food_aging", foodAging.save());
        tag.putString("selected", selected.toString());
        tag.putUUID("food_owner", foodOwner);
        tag.putLong("food_lease_gen", foodLeaseGen);
        tag.putLong("food_lease_from", foodLeaseFrom);
        tag.putBoolean("food_lease_active", foodLeaseActive);
        if (foodLeasePos != null) tag.putLong("food_lease_pos", foodLeasePos.asLong());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("processing")) station = ProcessingStation.load(tag.getCompound("processing"), registries, 4, 5);
        if (tag.contains("food_aging")) foodAging.load(tag.getCompound("food_aging"));
        if (tag.contains("selected")) selected = ResourceLocation.parse(tag.getString("selected"));
        if (tag.hasUUID("food_owner")) foodOwner = tag.getUUID("food_owner");
        foodLeaseGen = tag.getLong("food_lease_gen");
        foodLeaseFrom = tag.getLong("food_lease_from");
        foodLeaseActive = tag.getBoolean("food_lease_active");
        foodLeasePos = tag.contains("food_lease_pos") ? BlockPos.of(tag.getLong("food_lease_pos")) : worldPosition.immutable();
        worker = null;
    }
}
