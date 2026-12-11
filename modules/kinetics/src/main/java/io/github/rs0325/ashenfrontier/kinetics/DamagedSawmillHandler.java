package io.github.rs0325.ashenfrontier.kinetics;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentBlock;
import io.github.rs0325.ashenfrontier.core.catalog.RelicEquipmentEntity;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNetworkManager;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticNode;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticSolver;
import io.github.rs0325.ashenfrontier.kinetics.network.KineticStatus;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeInput;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 既存遺物 core:damaged_sawmill の同ID修復・回転動力網接続・高速製材稼働・状態保持回収を担う。
 * 修復条件: core:gear ×1 + timber_board ×4 + 乾いた cordage ×2 + 工具操作（wooden_mallet または simple_wrench）。
 * 修復後: 触媒鋸刃不要、定格 ω_rated = 20.0 rad/s、破壊回収・再設置でも repaired=true を保持。
 */
public final class DamagedSawmillHandler {
    private static final int NEED_GEAR = 1;
    private static final int NEED_BOARDS = 4;
    private static final int NEED_CORDAGE = 2;
    private static final ResourceLocation FACILITY_ID = AshenFrontierCore.id("damaged_sawmill");

    private static final Map<RelicEquipmentEntity, RuntimeState> STATES = new WeakHashMap<>();
    private static boolean registered;

    private static final class RuntimeState {
        ProcessingStation station;
        KineticNode.NodeState kineticState = KineticNode.NodeState.IDLE;
        KineticStatus localStatus = KineticStatus.IDLE;
    }

    private DamagedSawmillHandler() {}

    public static void register() {
        if (registered) return;
        registered = true;

        KineticNode.Registry.registerAdapter(RelicEquipmentEntity.class, DamagedSawmillHandler::adaptKinetic);
        LogisticsEndpoint.Registry.registerAdapter(RelicEquipmentEntity.class, DamagedSawmillHandler::adaptLogistics);

        NeoForge.EVENT_BUS.addListener(DamagedSawmillHandler::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(DamagedSawmillHandler::onBreakBlock);
        NeoForge.EVENT_BUS.addListener(DamagedSawmillHandler::onPlaceBlock);
    }

    public static boolean isDamagedSawmill(RelicEquipmentEntity entity) {
        return entity.getBlockState().is(RelicContent.block("damaged_sawmill"));
    }

    public static boolean isRepaired(RelicEquipmentEntity entity) {
        return isDamagedSawmill(entity) && entity.domainData().getBoolean("repaired");
    }

    private static RuntimeState runtime(ServerLevel level, RelicEquipmentEntity entity) {
        RuntimeState rt = STATES.computeIfAbsent(entity, ignored -> new RuntimeState());
        if (rt.station == null) {
            CompoundTag data = entity.domainData();
            if (data.contains("station")) {
                rt.station = ProcessingStation.load(data.getCompound("station"), level.registryAccess(), 1, 2);
            } else {
                rt.station = new ProcessingStation(1, 2, 0.000001);
            }
        }
        return rt;
    }

    private static void saveStation(ServerLevel level, RelicEquipmentEntity entity, RuntimeState rt) {
        entity.domainData().put("station", rt.station.save(level.registryAccess()));
        entity.setChanged();
    }

    private static Optional<UUID> operatorTeamId(RelicEquipmentEntity entity) {
        CompoundTag data = entity.domainData();
        return data.hasUUID("operator_team") ? Optional.of(data.getUUID("operator_team")) : Optional.empty();
    }

    private static void recordOperator(RelicEquipmentEntity entity, ServerPlayer player) {
        if (player.getServer() == null) return;
        UUID teamId = UUID.fromString(TeamData.get(player.getServer()).ensurePersonalTeam(player).id());
        entity.domainData().putUUID("operator_team", teamId);
        entity.setChanged();
    }

    private static void onPlaceBlock(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel serverLevel)) return;
        if (!event.getPlacedBlock().is(RelicContent.block("damaged_sawmill"))) return;
        if (serverLevel.getBlockEntity(event.getPos()) instanceof RelicEquipmentEntity entity) {
            if (event.getEntity() instanceof ServerPlayer player) {
                recordOperator(entity, player);
            }
            if (isRepaired(entity)) {
                KineticNetworkManager.get(serverLevel).markTopologyDirty(event.getPos());
            }
        }
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!event.getLevel().getBlockState(event.getPos()).is(RelicContent.block("damaged_sawmill"))) return;
        if (event.getEntity() instanceof ServerPlayer player
                && event.getLevel() instanceof ServerLevel serverLevel
                && serverLevel.getBlockEntity(event.getPos()) instanceof RelicEquipmentEntity entity) {
            interact(serverLevel, entity, player, event.getHand(), event.getFace());
        }
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    private static void onBreakBlock(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!event.getState().is(RelicContent.block("damaged_sawmill"))) return;
        if (!(level.getBlockEntity(event.getPos()) instanceof RelicEquipmentEntity entity)) return;

        double x = event.getPos().getX() + 0.5;
        double y = event.getPos().getY() + 0.5;
        double z = event.getPos().getZ() + 0.5;
        CompoundTag data = entity.domainData();
        if (entity.preserveOnBreak()) {
            // 修復済み本体の状態保持回収前に、内部加工中アイテムを世界へ返却して複製・消失を防ぐ
            RuntimeState rt = runtime(level, entity);
            for (int i = 0; i < rt.station.inputSlots(); i++) {
                ItemStack in = rt.station.input(i);
                if (!in.isEmpty()) {
                    Containers.dropItemStack(level, x, y, z, in);
                    rt.station.clearInput(level, i);
                }
            }
            for (int i = 0; i < rt.station.outputSlots(); i++) {
                ItemStack out = rt.station.output(i);
                if (!out.isEmpty()) {
                    Containers.dropItemStack(level, x, y, z, out);
                    rt.station.clearOutput(level, i);
                }
            }
            data.remove("station");
            STATES.remove(entity);
            KineticNetworkManager.get(level).markTopologyDirty(event.getPos());
            return;
        }
        STATES.remove(entity);
        if (event.getPlayer().isCreative()) return;
        int gear = data.getInt("repair_gear");
        int boards = data.getInt("repair_boards");
        int cordage = data.getInt("repair_cordage");
        if (gear > 0) Containers.dropItemStack(level, x, y, z, new ItemStack(RelicContent.item("gear"), gear));
        if (boards > 0) Containers.dropItemStack(level, x, y, z, new ItemStack(KineticsContent.item("timber_board"), boards));
        if (cordage > 0) Containers.dropItemStack(level, x, y, z, new ItemStack(PrimitiveContent.item("cordage"), cordage));
    }

    /** 修復操作または修復済み製材機の入出力・確認操作。 */
    public static void interact(ServerLevel level, RelicEquipmentEntity entity, ServerPlayer player, InteractionHand hand, Direction face) {
        // damaged_sawmill 調査実績を研究条件へ報告
        ResearchManager.report(player, AshenFrontierCore.id("kinetics_event"), "rotary_processing_ready");

        if (!isRepaired(entity)) {
            handleRepair(level, entity, player, hand);
            return;
        }
        recordOperator(entity, player);
        RuntimeState rt = runtime(level, entity);
        ItemStack held = player.getItemInHand(hand);

        if (held.isEmpty() && player.isShiftKeyDown() && face == Direction.UP) {
            boolean nextMode = !entity.domainData().getBoolean("shaft_mode");
            entity.domainData().putBoolean("shaft_mode", nextMode);
            if (rt.station.active()) rt.station.cancel(level);
            saveStation(level, entity, rt);
            KineticNetworkManager.get(level).markPowerDirty(entity.getBlockPos());
            KineticNetworkManager.get(level).flushNow();
            player.displayClientMessage(Component.translatable(
                    nextMode ? "kinetics.ashen_frontier.sawmill_mode_shaft" : "kinetics.ashen_frontier.sawmill_mode_board"), true);
            return;
        }

        if (held.is(KineticsContent.item("wooden_mallet"))) {
            var wear = held.get(ItemProperties.WEAR);
            if (wear != null && wear.value() + 1.0 > wear.maximum()) {
                player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.mallet_worn"), true);
                return;
            }
            Direction next = entity.getBlockState().getValue(RelicEquipmentBlock.FACING).getClockWise();
            level.setBlock(entity.getBlockPos(), entity.getBlockState().setValue(RelicEquipmentBlock.FACING, next), Block.UPDATE_ALL);
            if (!player.isCreative() && wear != null) {
                held.set(ItemProperties.WEAR, ItemProperties.Wear.of(Math.min(wear.maximum(), wear.value() + 1.0), wear.maximum()));
            }
            KineticNetworkManager.get(level).markTopologyDirty(entity.getBlockPos());
            KineticNetworkManager.get(level).flushNow();
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.rotated"), true);
            return;
        }

        if (!held.isEmpty()) {
            int requested = player.isShiftKeyDown() ? held.getCount() : 1;
            ItemStack remainder = rt.station.addInput(level, 0, held.copyWithCount(requested), false);
            int inserted = requested - remainder.getCount();
            if (inserted > 0) {
                if (!player.isCreative()) held.shrink(inserted);
                saveStation(level, entity, rt);
                KineticNetworkManager.get(level).markPowerDirty(entity.getBlockPos());
                KineticNetworkManager.get(level).flushNow();
                describe(rt, player);
            } else {
                player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.input_rejected"), true);
            }
            return;
        }

        boolean moved = false;
        for (int i = 0; i < rt.station.outputSlots(); i++) {
            ItemStack out = rt.station.output(i);
            if (!out.isEmpty()) {
                ItemStack taken = rt.station.takeOutput(level, i, out.getCount());
                if (!taken.isEmpty()) {
                    giveOrDrop(player, taken);
                    moved = true;
                }
            }
        }
        if (player.isShiftKeyDown()) {
            ItemStack in = rt.station.input(0);
            if (!in.isEmpty()) {
                rt.station.setInput(level, 0, ItemStack.EMPTY);
                giveOrDrop(player, in);
                moved = true;
            }
        }
        if (moved) {
            saveStation(level, entity, rt);
            KineticNetworkManager.get(level).markPowerDirty(entity.getBlockPos());
            KineticNetworkManager.get(level).flushNow();
        }
        describe(rt, player);
    }

    private static void handleRepair(ServerLevel level, RelicEquipmentEntity entity, ServerPlayer player, InteractionHand hand) {
        if (!player.isCreative()
                && !ResearchManager.isUnlocked(player, AshenFrontierCore.id("t1/rotary_processing"))) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.research_required",
                    Component.translatable("research.ashen_frontier.t1.rotary_processing")), true);
            return;
        }
        CompoundTag data = entity.domainData();
        ItemStack held = player.getItemInHand(hand);
        int gear = data.getInt("repair_gear");
        int boards = data.getInt("repair_boards");
        int cordage = data.getInt("repair_cordage");

        if (held.is(RelicContent.item("gear")) && gear < NEED_GEAR) {
            int add = Math.min(NEED_GEAR - gear, player.isShiftKeyDown() ? held.getCount() : 1);
            data.putInt("repair_gear", gear + add);
            if (!player.isCreative()) held.shrink(add);
            entity.setChanged();
            sendRepairProgress(player, data);
            return;
        }
        if (held.is(KineticsContent.item("timber_board")) && boards < NEED_BOARDS) {
            int add = Math.min(NEED_BOARDS - boards, player.isShiftKeyDown() ? held.getCount() : 1);
            data.putInt("repair_boards", boards + add);
            if (!player.isCreative()) held.shrink(add);
            entity.setChanged();
            sendRepairProgress(player, data);
            return;
        }
        if (held.is(PrimitiveContent.item("cordage")) && cordage < NEED_CORDAGE) {
            boolean dry = held.getOrDefault(NatureProperties.MOISTURE.get(), 0.0) == 0.0;
            if (!dry) {
                player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.sawmill_repair_requirements"), true);
                return;
            }
            int add = Math.min(NEED_CORDAGE - cordage, player.isShiftKeyDown() ? held.getCount() : 1);
            data.putInt("repair_cordage", cordage + add);
            if (!player.isCreative()) held.shrink(add);
            entity.setChanged();
            sendRepairProgress(player, data);
            return;
        }
        boolean isTool = held.is(KineticsContent.item("wooden_mallet")) || held.is(RelicContent.item("simple_wrench"));
        if (isTool && gear >= NEED_GEAR && boards >= NEED_BOARDS && cordage >= NEED_CORDAGE) {
            var wear = held.get(ItemProperties.WEAR);
            if (wear != null && wear.value() + 1.0 > wear.maximum()) {
                player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.mallet_worn"), true);
                return;
            }
            if (!player.isCreative() && wear != null) {
                held.set(ItemProperties.WEAR, ItemProperties.Wear.of(Math.min(wear.maximum(), wear.value() + 1.0), wear.maximum()));
            }
            data.putBoolean("repaired", true);
            recordOperator(entity, player);
            KineticNetworkManager.get(level).markTopologyDirty(entity.getBlockPos());
            KineticNetworkManager.get(level).flushNow();
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.sawmill_repaired"), true);
            return;
        }
        sendRepairProgress(player, data);
    }

    private static void sendRepairProgress(ServerPlayer player, CompoundTag data) {
        int gear = data.getInt("repair_gear");
        int boards = data.getInt("repair_boards");
        int cordage = data.getInt("repair_cordage");
        if (gear >= NEED_GEAR && boards >= NEED_BOARDS && cordage >= NEED_CORDAGE) {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.sawmill_repair_ready_tool"), true);
        } else {
            player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.sawmill_repair_progress",
                    gear, NEED_GEAR, boards, NEED_BOARDS, cordage, NEED_CORDAGE), true);
        }
    }

    private static void describe(RuntimeState rt, ServerPlayer player) {
        KineticStatus st = rt.kineticState.status() == KineticStatus.RUNNING ? rt.localStatus : rt.kineticState.status();
        player.displayClientMessage(Component.translatable("kinetics.ashen_frontier.inspect",
                Component.translatable(st.translationKey()),
                String.format(Locale.ROOT, "%.2f", Math.abs(rt.kineticState.omegaRadS())),
                String.format(Locale.ROOT, "%.1f", rt.kineticState.torqueNm()),
                String.format(Locale.ROOT, "%.1f", rt.kineticState.loadPowerW()),
                0), true);
    }

    private static void giveOrDrop(ServerPlayer player, ItemStack stack) {
        if (!player.getInventory().add(stack)) player.drop(stack, false);
    }

    private static Optional<RecipeHolder<CommonRecipe>> findStartableRecipe(ServerLevel level, RelicEquipmentEntity entity, ProcessingStation station) {
        if (station.input(0).isEmpty()) return Optional.empty();
        boolean shaftMode = entity.domainData().getBoolean("shaft_mode");
        RecipeInput input = new RecipeInput() {
            @Override public ItemStack getItem(int slot) { return station.input(slot); }
            @Override public int size() { return station.inputSlots(); }
        };
        for (var holder : level.getRecipeManager().getRecipes()) {
            if (!(holder.value() instanceof CommonRecipe recipe)) continue;
            if (!recipe.conditions().facility().filter(FACILITY_ID::equals).isPresent()) continue;
            boolean isShaftRecipe = holder.id().getPath().contains("wooden_shaft");
            if (shaftMode != isShaftRecipe) continue;
            if (recipe.ingredientSlots(input).isEmpty()) continue;
            if (!hasOutputRoom(station, recipe.outputs())) continue;
            return Optional.of(new RecipeHolder<>(holder.id(), recipe));
        }
        return Optional.empty();
    }

    private static boolean hasOutputRoom(ProcessingStation station, List<ItemStack> products) {
        ItemStack[] sim = new ItemStack[station.outputSlots()];
        for (int i = 0; i < sim.length; i++) sim[i] = station.output(i);
        for (ItemStack product : products) {
            int remaining = product.getCount();
            for (ItemStack s : sim) {
                if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, product)) {
                    int add = Math.min(remaining, s.getMaxStackSize() - s.getCount());
                    s.grow(add);
                    remaining -= add;
                    if (remaining <= 0) break;
                }
            }
            for (int i = 0; i < sim.length && remaining > 0; i++) {
                if (sim[i].isEmpty()) {
                    int add = Math.min(remaining, product.getMaxStackSize());
                    sim[i] = product.copyWithCount(add);
                    remaining -= add;
                }
            }
            if (remaining > 0) return false;
        }
        return true;
    }

    private static KineticNode adaptKinetic(ServerLevel level, RelicEquipmentEntity entity) {
        if (!isRepaired(entity)) return null;
        return new KineticNode() {
            @Override
            public int coaxialPortSign(ServerLevel lvl, Direction face) {
                Direction back = entity.getBlockState().getValue(RelicEquipmentBlock.FACING).getOpposite();
                return face == back ? 1 : 0;
            }

            @Override
            public List<Edge> kineticEdges(ServerLevel lvl) {
                return coaxialNeighborEdges(lvl, entity.getBlockPos());
            }

            @Override
            public KineticSolver.NodeSpec kineticSpec(ServerLevel lvl) {
                RuntimeState rt = runtime(lvl, entity);
                boolean active = rt.station.active() || findStartableRecipe(lvl, entity, rt.station).isPresent();
                KineticSolver.LoadSpec load = active
                        ? new KineticSolver.LoadSpec(
                                true,
                                RotaryMachinePhysics.SAWMILL_REQ_TORQUE_NM,
                                RotaryMachinePhysics.SAWMILL_VISCOUS,
                                RotaryMachinePhysics.SAWMILL_MIN_OMEGA
                        )
                        : KineticSolver.LoadSpec.NONE;
                return new KineticSolver.NodeSpec(
                        RotaryMachinePhysics.SAWMILL_IDLE_FRICTION_NM,
                        0.0,
                        RotaryMachinePhysics.DAMAGED_SAWMILL_RATED_TORQUE_NM,
                        RotaryMachinePhysics.DAMAGED_SAWMILL_RATED_OMEGA,
                        KineticSolver.SourceSpec.NONE,
                        load
                );
            }

            @Override
            public void onKineticState(ServerLevel lvl, NodeState state) {
                RuntimeState rt = runtime(lvl, entity);
                rt.kineticState = state;
                boolean work = rt.station.active() || findStartableRecipe(lvl, entity, rt.station).isPresent();
                if (state.status() != KineticStatus.RUNNING) {
                    rt.localStatus = state.status();
                } else if (work && Math.abs(state.omegaRadS()) < RotaryMachinePhysics.SAWMILL_MIN_OMEGA - 1e-9) {
                    rt.localStatus = KineticStatus.UNDERSPEED;
                } else {
                    rt.localStatus = work ? KineticStatus.RUNNING : KineticStatus.IDLE;
                }
            }

            @Override
            public void onKineticWearTick(ServerLevel lvl, NodeState current, double dtSeconds) {
                if (current.status() != KineticStatus.RUNNING) return;
                RuntimeState rt = runtime(lvl, entity);
                double absOmega = Math.abs(current.omegaRadS());
                if (absOmega < RotaryMachinePhysics.SAWMILL_MIN_OMEGA - 1e-9) {
                    rt.localStatus = KineticStatus.UNDERSPEED;
                    return;
                }
                Optional<UUID> teamOpt = operatorTeamId(entity);
                if (!rt.station.active()) {
                    var candidate = findStartableRecipe(lvl, entity, rt.station);
                    if (candidate.isEmpty()) {
                        rt.localStatus = KineticStatus.IDLE;
                        return;
                    }
                    if (!rt.station.start(lvl, teamOpt, candidate.get().id(), FACILITY_ID, Optional.empty())) {
                        rt.localStatus = KineticStatus.IDLE;
                        return;
                    }
                }
                rt.localStatus = KineticStatus.RUNNING;
                double powerW = current.loadPowerW();
                if (powerW <= 0.0) {
                    powerW = (RotaryMachinePhysics.SAWMILL_REQ_TORQUE_NM + RotaryMachinePhysics.SAWMILL_VISCOUS * absOmega) * absOmega;
                }
                rt.station.advance(lvl, teamOpt, FACILITY_ID, Optional.empty(), powerW * dtSeconds);
                if (rt.station.finish(lvl, teamOpt, FACILITY_ID, Optional.empty())) {
                    var next = findStartableRecipe(lvl, entity, rt.station);
                    if (next.isPresent()) {
                        rt.station.start(lvl, teamOpt, next.get().id(), FACILITY_ID, Optional.empty());
                    } else {
                        rt.localStatus = KineticStatus.IDLE;
                        KineticNetworkManager.get(lvl).markPowerDirty(entity.getBlockPos());
                    }
                }
                saveStation(lvl, entity, rt);
            }
        };
    }

    private static LogisticsEndpoint adaptLogistics(RelicEquipmentEntity entity) {
        if (!isRepaired(entity)) return null;
        return new LogisticsEndpoint() {
            @Override
            public ItemStack insert(ServerLevel level, Direction side, ItemStack stack, boolean simulate) {
                RuntimeState rt = runtime(level, entity);
                ItemStack remainder = rt.station.addInput(level, 0, stack, simulate);
                if (!simulate && remainder.getCount() != stack.getCount()) {
                    saveStation(level, entity, rt);
                    KineticNetworkManager.get(level).markPowerDirty(entity.getBlockPos());
                }
                return remainder;
            }

            @Override
            public ItemStack extract(ServerLevel level, Direction side, int maxCount, boolean simulate) {
                if (maxCount <= 0) return ItemStack.EMPTY;
                RuntimeState rt = runtime(level, entity);
                for (int i = 0; i < rt.station.outputSlots(); i++) {
                    ItemStack out = rt.station.output(i);
                    if (!out.isEmpty()) {
                        int take = Math.min(maxCount, out.getCount());
                        if (simulate) return out.copyWithCount(take);
                        ItemStack extracted = rt.station.takeOutput(level, i, take);
                        if (!extracted.isEmpty()) {
                            saveStation(level, entity, rt);
                            KineticNetworkManager.get(level).markPowerDirty(entity.getBlockPos());
                        }
                        return extracted;
                    }
                }
                return ItemStack.EMPTY;
            }
        };
    }

    /** GameTest/内部照会用に修復済み遺物製材機のProcessingStationを参照する。 */
    public static ProcessingStation stationOf(ServerLevel level, RelicEquipmentEntity entity) {
        return runtime(level, entity).station;
    }

    public static boolean isRepairedItemStack(ItemStack stack) {
        if (!stack.is(RelicContent.item("damaged_sawmill"))) return false;
        var data = stack.get(DataComponents.BLOCK_ENTITY_DATA);
        return data != null && data.copyTag().getCompound("domain_data").getBoolean("repaired");
    }
}
