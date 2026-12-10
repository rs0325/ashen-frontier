package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.NbtLists;
import io.github.rs0325.ashenfrontier.core.food.FoodProperties;
import io.github.rs0325.ashenfrontier.core.food.FoodStorage;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.material.PushReaction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 気絶時の所持品を時間制限なしで保持する独自コンテナエンティティ。
 * 本人および同チームメンバーのみ回収でき、既存遺留品を上書きしない。
 */
public final class BelongingsEntity extends Entity {
    public enum ClaimResult {
        CLAIMED_ALL,
        CLAIMED_PARTIAL,
        FULL,
        DENIED,
        ALREADY_CLAIMED
    }

    private UUID belongingsId = UUID.randomUUID();
    private UUID ownerId;
    private String ownerName = "";
    private String teamId = "";
    private long createdTick;
    private boolean claimed;
    private final ArrayList<ItemStack> items = new ArrayList<>();
    private final ArrayList<BelongingsLedger.ClaimRecord> claims = new ArrayList<>();

    public BelongingsEntity(EntityType<? extends BelongingsEntity> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.setInvulnerable(true);
    }

    public void initialize(UUID belongingsId, UUID ownerId, String ownerName, String teamId,
                           long createdTick, List<ItemStack> stacks) {
        this.belongingsId = belongingsId;
        this.ownerId = ownerId;
        this.ownerName = ownerName == null ? "" : ownerName;
        this.teamId = teamId == null ? "" : teamId;
        this.createdTick = createdTick;
        this.claimed = false;
        this.items.clear();
        for (var stack : stacks) {
            if (!stack.isEmpty()) {
                this.items.add(stack.copy());
            }
        }
    }

    public UUID belongingsId() { return belongingsId; }
    public UUID ownerId() { return ownerId; }
    public String ownerName() { return ownerName; }
    public String teamId() { return teamId; }
    public long createdTick() { return createdTick; }
    public boolean isClaimed() { return claimed; }
    public List<ItemStack> storedItems() { return items; }
    public List<BelongingsLedger.ClaimRecord> claimHistory() { return List.copyOf(claims); }

    public int totalItemCount() {
        int total = 0;
        for (var stack : items) {
            total += stack.getCount();
        }
        return total;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (level() instanceof ServerLevel serverLevel) {
            if (claimed || BelongingsLedger.get(serverLevel.getServer()).isClaimed(belongingsId)) {
                claimed = true;
                discard();
                return;
            }
            FoodStorageService.remember(this);
        }
    }

    @Override
    public boolean canUsePortal(boolean allowPassengers) {
        return false;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved() && !claimed;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean fireImmune() {
        return true;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean ignoreExplosion(Explosion explosion) {
        return true;
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE;
    }

    @Override
    public void checkDespawn() {}

    @Override
    protected void onBelowWorld() {}

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer serverPlayer) {
            claim(serverPlayer);
            return InteractionResult.CONSUME;
        }
        return InteractionResult.PASS;
    }

    /** サーバースレッド上で権限を確認し、格納可能な分だけ回収して履歴を確定する。 */
    public ClaimResult claim(ServerPlayer actor) {
        if (!(level() instanceof ServerLevel serverLevel)) return ClaimResult.ALREADY_CLAIMED;
        if (!actor.isAlive()) return ClaimResult.DENIED;
        var server = serverLevel.getServer();
        var ledger = BelongingsLedger.get(server);
        if (claimed || isRemoved() || items.isEmpty() || ledger.isClaimed(belongingsId)) {
            claimed = true;
            if (!isRemoved()) discard();
            return ClaimResult.ALREADY_CLAIMED;
        }
        var teams = TeamData.get(server);
        String currentOwnerTeam = ownerId == null ? teamId
                : teams.teamFor(ownerId).map(TeamData.Team::id).orElse(teamId);
        String actorTeam = teams.teamFor(actor.getUUID()).map(TeamData.Team::id).orElse("");
        if (!Fainting.canRecover(ownerId, currentOwnerTeam, actor.getUUID(), actorTeam)) {
            actor.displayClientMessage(Component.translatable("survival.ashen_frontier.belongings.denied"), true);
            return ClaimResult.DENIED;
        }

        FoodStorageData.get(serverLevel).capture(getUUID(), serverLevel, blockPosition());
        int moved = 0;
        boolean movedStorageFood = false;
        for (int i = 0; i < items.size(); i++) {
            var stored = items.get(i);
            if (stored.isEmpty()) continue;
            int before = stored.getCount();
            var candidate = stored.copy();
            actor.getInventory().add(candidate);
            int taken = before - candidate.getCount();
            if (taken > 0) {
                moved += taken;
                if (stored.has(FoodProperties.STORAGE)) {
                    movedStorageFood = true;
                }
                items.set(i, candidate.isEmpty() ? ItemStack.EMPTY : candidate);
            }
        }
        items.removeIf(ItemStack::isEmpty);

        if (moved == 0) {
            actor.displayClientMessage(Component.translatable("survival.ashen_frontier.belongings.full"), true);
            return ClaimResult.FULL;
        }

        if (movedStorageFood) {
            FoodStorageService.remember(actor);
            for (int slot = 0; slot < actor.getInventory().getContainerSize(); slot++) {
                var stack = actor.getInventory().getItem(slot);
                if (stack.has(FoodProperties.STORAGE)) {
                    FoodStorage.observe(serverLevel, actor.getUUID(), actor.blockPosition(), stack);
                }
            }
        }
        actor.inventoryMenu.broadcastChanges();

        int remaining = totalItemCount();
        long now = serverLevel.getGameTime();
        claims.add(new BelongingsLedger.ClaimRecord(actor.getUUID(), now, moved));
        ledger.recordClaim(belongingsId, actor.getUUID(), now, moved, remaining);

        if (items.isEmpty()) {
            claimed = true;
            FoodStorageData.get(serverLevel).reconcile(getUUID(), Map.of());
            discard();
            actor.displayClientMessage(Component.translatable("survival.ashen_frontier.belongings.claimed"), true);
            return ClaimResult.CLAIMED_ALL;
        }
        actor.displayClientMessage(Component.translatable("survival.ashen_frontier.belongings.partial", remaining), true);
        return ClaimResult.CLAIMED_PARTIAL;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        if (!tag.contains("format", Tag.TAG_INT) || tag.getInt("format") != 1) {
            throw new IllegalArgumentException("未知の遺留品エンティティ保存形式です");
        }
        if (!tag.hasUUID("belongings_id")) {
            throw new IllegalArgumentException("遺留品エンティティのIDが欠落しています");
        }
        belongingsId = tag.getUUID("belongings_id");
        ownerId = tag.hasUUID("owner_id") ? tag.getUUID("owner_id") : null;
        ownerName = tag.getString("owner_name");
        teamId = tag.getString("team_id");
        createdTick = tag.getLong("created_tick");
        claimed = tag.getBoolean("claimed");
        items.clear();
        for (var element : NbtLists.read(tag, "items", Tag.TAG_COMPOUND)) {
            var parsed = ItemStack.parse(registryAccess(), element);
            if (parsed.isEmpty() || parsed.get().isEmpty()) {
                throw new IllegalArgumentException("遺留品エンティティ内のアイテム読込に失敗しました");
            }
            items.add(parsed.get());
        }
        claims.clear();
        for (var element : NbtLists.read(tag, "claims", Tag.TAG_COMPOUND)) {
            var row = (CompoundTag) element;
            if (!row.hasUUID("actor")) {
                throw new IllegalArgumentException("遺留品回収履歴のactor UUIDが欠落しています");
            }
            claims.add(new BelongingsLedger.ClaimRecord(
                    row.getUUID("actor"), row.getLong("tick"), row.getInt("count")));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putInt("format", 1);
        tag.putUUID("belongings_id", belongingsId);
        if (ownerId != null) tag.putUUID("owner_id", ownerId);
        tag.putString("owner_name", ownerName);
        tag.putString("team_id", teamId);
        tag.putLong("created_tick", createdTick);
        tag.putBoolean("claimed", claimed);
        var itemList = new ListTag();
        for (var stack : items) {
            if (!stack.isEmpty()) {
                itemList.add(stack.save(registryAccess()));
            }
        }
        tag.put("items", itemList);
        var claimList = new ListTag();
        for (var claim : claims) {
            var row = new CompoundTag();
            row.putUUID("actor", claim.actorId());
            row.putLong("tick", claim.tick());
            row.putInt("count", claim.itemCount());
            claimList.add(row);
        }
        tag.put("claims", claimList);
    }
}
