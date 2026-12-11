package io.github.rs0325.ashenfrontier.core.food;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.catalog.RelicProperties;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.UUID;

/** survival未接続時を含むIntakeItemの使用開始拒否とクライアント停止通知の回帰テスト。 */
@GameTestHolder(AshenFrontierCore.MOD_ID)
@PrefixGameTestTemplate(false)
public final class IntakeItemGameTests {
    private IntakeItemGameTests() {}

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID, batch = "intake_item_core")
    public static void fullHungerAndDisconnectedFoodUseDoNotStartUsing(GameTestHelper h) {
        var level = h.getLevel();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(UUID.randomUUID(), "core257"), ClientInformation.createDefault());
        int[] cancels = {0};
        new ServerGamePacketListenerImpl(level.getServer(), new Connection(PacketFlow.SERVERBOUND), player,
                CommonListenerCookie.createInitial(player.getGameProfile(), false)) {
            @Override public void send(Packet<?> packet) { record(packet); }
            @Override public void send(Packet<?> packet, PacketSendListener listener) { record(packet); }
            @Override public boolean hasChannel(ResourceLocation id) { return id.equals(FoodUseCancel.TYPE.id()); }
            private void record(Packet<?> packet) {
                if (packet instanceof ClientboundCustomPayloadPacket p && p.payload() instanceof FoodUseCancel) cancels[0]++;
            }
        };
        try {
            var canItem = (IntakeItem) RelicContent.item("canned_food");
            var can = new ItemStack(canItem, 2);
            var confirmedOrigin = new FoodOrigin("earth_002", "core257", "canned_food", UUID.randomUUID(), FoodOrigin.State.CONFIRMED);
            var confirmedCan = can.copy();
            confirmedCan.set(FoodProperties.EVIDENCE, new FoodEvidence(confirmedOrigin, "ashen_frontier:canned_food", "canned_food", true, "core257", 1));

            // クライアント側事前判定: 満腹時は不可、空腹でも由来なし・未調理は不可、空腹かつ確定由来ありは可
            player.getFoodData().setFoodLevel(20);
            h.assertTrue(!canItem.canClientStart(player, confirmedCan), "クライアント判定: 満腹時は食品不可");
            player.getFoodData().setFoodLevel(10);
            h.assertTrue(!canItem.canClientStart(player, can), "クライアント判定: 由来なし食品は不可");
            h.assertTrue(canItem.canClientStart(player, confirmedCan), "クライアント判定: 空腹かつ確定由来あり食品は可");

            var rawItem = (IntakeItem) NatureContent.item("barley_grain");
            var rawStack = new ItemStack(rawItem, 1);
            var rawOrigin = new FoodOrigin("earth_002", "core257", "shelter_food_soil", UUID.randomUUID(), FoodOrigin.State.CONFIRMED);
            rawStack.set(FoodProperties.EVIDENCE, new FoodEvidence(rawOrigin, "ashen_frontier:barley_grain", "barley_grain", true, "core257", 1));
            h.assertTrue(!rawItem.canClientStart(player, rawStack), "クライアント判定: 未調理品は不可");

            var waterItem = (IntakeItem) RelicContent.item("sealed_water_container");
            var waterStack = new ItemStack(waterItem, 1);
            var waterOrigin = new FoodOrigin("earth_002", "core257", "clean_water", UUID.randomUUID(), FoodOrigin.State.CONFIRMED);
            waterStack.set(FoodProperties.EVIDENCE, new FoodEvidence(waterOrigin, "ashen_frontier:clean_water", "water", true, "core257", 1));
            player.getFoodData().setFoodLevel(20);
            h.assertTrue(waterItem.canClientStart(player, waterStack), "クライアント判定: 満腹でも残量あり飲水は可");
            waterStack.set(RelicProperties.CONTENT_MASS, 0.0);
            h.assertTrue(!waterItem.canClientStart(player, waterStack), "クライアント判定: 空水容器は不可");

            // サーバー側: survival未接続時は拒否し、使用状態を残さずクライアント停止通知を送る
            player.setItemInHand(InteractionHand.MAIN_HAND, confirmedCan);
            player.getFoodData().setFoodLevel(10);
            var disconnected = confirmedCan.getItem().use(level, player, InteractionHand.MAIN_HAND);
            h.assertTrue(disconnected.getResult() == InteractionResult.FAIL, "survival未接続時はFAILを返す");
            h.assertTrue(!player.isUsingItem() && player.getItemInHand(InteractionHand.MAIN_HAND).getCount() == 2, "未接続時は使用開始せず未消費");
            h.assertTrue(cancels[0] == 1, "未接続拒否でクライアント停止通知を送信");
            h.succeed();
        } finally {
            player.discard();
        }
    }
}
