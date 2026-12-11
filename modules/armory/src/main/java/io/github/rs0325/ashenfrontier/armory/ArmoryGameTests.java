package io.github.rs0325.ashenfrontier.armory;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.MaterialData;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProfile;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipment;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.primitive.KnappingSurfaceEntity;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

@GameTestHolder(AshenFrontierArmory.MOD_ID)
@PrefixGameTestTemplate(false)
public class ArmoryGameTests {
    private static final BlockPos TABLE = new BlockPos(2, 2, 2);

    @GameTest(template = "empty", templateNamespace = AshenFrontierArmory.MOD_ID)
    public static void allEquipmentProfilesAndVanillaExclusion(GameTestHelper helper) {
        List<Item> allFourteen = new ArrayList<>();
        allFourteen.add(RelicContent.item("work_jacket"));
        allFourteen.add(RelicContent.item("work_boots"));
        allFourteen.add(RelicContent.item("protective_gloves"));
        for (String id : ArmoryContent.ORDERED_IDS) {
            allFourteen.add(ArmoryContent.item(id));
        }

        for (Item item : allFourteen) {
            ItemStack stack = item.getDefaultInstance();
            String key = BuiltInRegistries.ITEM.getKey(item).toString();
            check(stack.getMaxStackSize() == 1, "stacksTo(1)必須: " + key);
            var profile = EquipmentProfile.get(item).orElseThrow(() -> new AssertionError("EquipmentProfile欠落: " + key));
            var material = MaterialData.get(item).orElseThrow(() -> new AssertionError("MaterialData欠落: " + key));
            check(material.massKg() > 0.0, "質量は正: " + key);
            var wear = stack.get(ItemProperties.WEAR);
            check(wear != null && wear.value() == 0.0 && wear.maximum() == profile.initialWearMax(),
                    "初期摩耗不一致: " + key);
        }

        for (Item vanilla : List.of(Items.LEATHER_CHESTPLATE, Items.IRON_HELMET, Items.DIAMOND_BOOTS, Items.ELYTRA, Items.SHIELD)) {
            check(EquipmentProfile.get(vanilla).isEmpty(), "バニラ防具にEquipmentProfileが付いてはならない: " + vanilla);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierArmory.MOD_ID)
    public static void handsRightClickEquipSwapAndSaveReload(GameTestHelper helper) {
        ServerPlayer player = fakePlayer(helper, "armory_hands");
        ItemStack fiberGloves = ArmoryContent.item("fiber_gloves").getDefaultInstance();
        player.setItemInHand(InteractionHand.MAIN_HAND, fiberGloves);

        // 実プレイと同じ右クリック使用経路でHANDS装着
        var firstUse = player.getMainHandItem().use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        check(firstUse.getResult().consumesAction(), "繊維の手袋の右クリック装着が成功する");
        check(HandEquipment.get(player).is(ArmoryContent.item("fiber_gloves")), "HANDS枠に繊維の手袋が装着される");
        check(player.getMainHandItem().isEmpty(), "装着後のメインハンドは空になる");

        // 別の手袋を右クリックで即時交換
        ItemStack relicGloves = RelicContent.item("protective_gloves").getDefaultInstance();
        relicGloves.set(ItemProperties.WEAR, ItemProperties.Wear.of(42, 240));
        player.setItemInHand(InteractionHand.MAIN_HAND, relicGloves);
        var swapUse = player.getMainHandItem().use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        check(swapUse.getResult().consumesAction(), "保護手袋の右クリック交換が成功する");
        check(HandEquipment.get(player).is(RelicContent.item("protective_gloves")), "HANDS枠が保護手袋へ切り替わる");
        check(player.getMainHandItem().is(ArmoryContent.item("fiber_gloves")), "元の繊維の手袋がメインハンドへ戻る");

        // バニラ4部位（頭・胴）も右クリックで装着可能
        player.setItemInHand(InteractionHand.MAIN_HAND, RelicContent.item("work_jacket").getDefaultInstance());
        var jacketUse = player.getMainHandItem().use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        check(jacketUse.getResult().consumesAction()
                && player.getItemBySlot(EquipmentSlot.CHEST).is(RelicContent.item("work_jacket")),
                "作業上着の右クリック装着が成功する");

        // 保存・再ロードでHANDS装備と摩耗コンポーネントが保持される
        CompoundTag saved = player.saveWithoutId(new CompoundTag());
        ServerPlayer reloaded = fakePlayer(helper, "armory_hands_reloaded");
        reloaded.load(saved);
        ItemStack restored = HandEquipment.get(reloaded);
        check(restored.is(RelicContent.item("protective_gloves")), "保存再ロード後にHANDS装備が復元される");
        var restoredWear = restored.get(ItemProperties.WEAR);
        check(restoredWear != null && restoredWear.value() == 42.0 && restoredWear.maximum() == 240.0,
                "保存再ロード後にHANDS装備の摩耗値が保持される");

        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierArmory.MOD_ID)
    public static void knappingCraftingWetRejectionResearchAndDismantle(GameTestHelper helper) {
        long startTime = helper.getLevel().getGameTime();
        ServerPlayer player = fakePlayer(helper, "armory_knap");
        try {
            BlockPos tablePos = helper.absolutePos(TABLE);
            player.moveTo(tablePos.getX() + 0.5, tablePos.getY() + 1.0, tablePos.getZ() + 0.5);
            helper.getLevel().addNewPlayer(player);
            helper.getLevel().setBlockAndUpdate(tablePos, PrimitiveContent.SURFACE.get().defaultBlockState());
            KnappingSurfaceEntity table = (KnappingSurfaceEntity) helper.getLevel().getBlockEntity(tablePos);
            check(table != null, "台石BlockEntityが生成される");

            // 1. 研究なしで初日から布製防じんマスク製作：湿潤素材は拒否される
            selectRecipe(helper, table, player, AshenFrontierCore.id("armory/cloth_dust_mask"));
            ItemStack flake = PrimitiveContent.item("stone_flake").getDefaultInstance();
            player.setItemInHand(InteractionHand.MAIN_HAND, flake);
            useTable(helper, table, player, Direction.UP);

            ItemStack wetCloth = PrimitiveContent.item("fiber_cloth").getDefaultInstance();
            wetCloth.set(NatureProperties.MOISTURE, 0.2);
            player.setItemInHand(InteractionHand.MAIN_HAND, wetCloth);
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("cordage").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);

            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.UP);
            check(!isTableActive(helper, table), "湿潤な繊維布ではマスク製作を開始できない");

            // 湿潤素材を回収し、乾燥素材で製作成功＋工具保持摩耗+1＋4枚+火口1個出力
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.NORTH);
            player.setShiftKeyDown(false);
            player.getInventory().clearContent();

            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("stone_flake").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("fiber_cloth").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("cordage").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);

            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.UP);
            check(isTableActive(helper, table), "乾燥素材で初日マスク製作を開始できる");
            advance(helper, table, 15 * 20);
            check(!isTableActive(helper, table), "15実秒後にマスク製作が完了する");

            // 空手右クリックで全5出力（マスク×4 + 火口×1）を回収
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.UP);
            check(countInInventory(player, ArmoryContent.item("cloth_dust_mask")) == 4, "布製防じんマスク4枚を回収");
            check(countInInventory(player, PrimitiveContent.item("tinder")) == 1, "端材の火口1個を回収");

            // 工具が保持され摩耗+1されていることを確認
            player.setShiftKeyDown(true);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.NORTH);
            player.setShiftKeyDown(false);
            ItemStack returnedFlake = findInInventory(player, PrimitiveContent.item("stone_flake"));
            check(!returnedFlake.isEmpty() && returnedFlake.get(ItemProperties.WEAR).value() == 1.0,
                    "触媒工具が保持され摩耗が+1される");

            // 2. t0/fiberworking 解放後に繊維布＋繊維の上衣を製作し、t0/protective_clothing が解放される
            player.getInventory().clearContent();
            player.setItemInHand(InteractionHand.MAIN_HAND, io.github.rs0325.ashenfrontier.core.catalog.NatureContent.item("plant_fiber").getDefaultInstance());
            ResearchManager.report(player, AshenFrontierCore.id("primitive_observation"), "fiber");
            ResearchManager.report(player, AshenFrontierCore.id("primitive_crafting"), "cordage");
            check(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/fiberworking")), "前提研究 t0/fiberworking が解放済み");

            // fiber_cloth 製造実績（primitive_crafting:fiber_cloth）と fiber_tunic 台石製作で t0/protective_clothing 解放
            ResearchManager.report(player, AshenFrontierCore.id("primitive_crafting"), "fiber_cloth");
            selectRecipe(helper, table, player, AshenFrontierCore.id("armory/fiber_tunic"));
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("stone_flake").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("fiber_cloth").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("cordage").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.UP);
            advance(helper, table, 25 * 20);
            check(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/protective_clothing")),
                    "基本衣類製作で t0/protective_clothing が解放される");
            useTable(helper, table, player, Direction.UP);

            // 3. 摩耗した自製衣類を台石へ直接右クリック投入して解体（装着されないことも確認）
            ItemStack wornTunic = findInInventory(player, ArmoryContent.item("fiber_tunic"));
            check(!wornTunic.isEmpty(), "繊維の上衣を回収済み");
            wornTunic.set(ItemProperties.WEAR, ItemProperties.Wear.of(96, 96));
            selectRecipe(helper, table, player, AshenFrontierCore.id("armory/dismantle_fiber_tunic"));
            player.setItemInHand(InteractionHand.MAIN_HAND, wornTunic.copy());
            useTable(helper, table, player, Direction.UP);
            check(player.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "台石への投入時に上衣を誤装着しない");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.UP);
            advance(helper, table, 10 * 20);
            player.getInventory().clearContent();
            useTable(helper, table, player, Direction.UP);
            check(countInInventory(player, PrimitiveContent.item("tinder")) == 4, "繊維の上衣(0.8kg)解体で火口4個を得る");
        } finally {
            setTime(helper, startTime);
            player.discard();
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierArmory.MOD_ID)
    public static void repairLoopStopsAtFloorAndCartridgeSwapRestoresFull(GameTestHelper helper) {
        ServerPlayer player = fakePlayer(helper, "armory_repair");

        // 1. 軽量衣類補修：fiber_gloves (M0=96, Mmin=29) を反復補修して上限が29で止まる
        ItemStack gloves = ArmoryContent.item("fiber_gloves").getDefaultInstance();
        // 新品（摩耗0）は補修不可
        ItemStack unwornResult = craft2x2(player, gloves.copy(),
                PrimitiveContent.item("cordage").getDefaultInstance(),
                PrimitiveContent.item("cordage").getDefaultInstance());
        check(unwornResult.isEmpty(), "新品の手袋は補修対象外");

        // 湿潤cordageでは補修不可
        gloves.set(ItemProperties.WEAR, ItemProperties.Wear.of(80, 96));
        ItemStack wetCordage = PrimitiveContent.item("cordage").getDefaultInstance();
        wetCordage.set(NatureProperties.MOISTURE, 0.1);
        check(craft2x2(player, gloves.copy(), wetCordage, PrimitiveContent.item("cordage").getDefaultInstance()).isEmpty(),
                "湿潤な補修材は拒否される");

        // 乾燥cordage×2で反復補修：96 -> 86 -> 76 -> 66 -> 56 -> 46 -> 36 -> 29 -> 29
        double[] expectedMax = {86, 76, 66, 56, 46, 36, 29, 29};
        for (double expected : expectedMax) {
            gloves.set(ItemProperties.WEAR, ItemProperties.Wear.of(gloves.get(ItemProperties.WEAR).maximum(), gloves.get(ItemProperties.WEAR).maximum()));
            ItemStack repaired = craft2x2(player, gloves,
                    PrimitiveContent.item("cordage").getDefaultInstance(),
                    PrimitiveContent.item("cordage").getDefaultInstance());
            check(repaired.is(ArmoryContent.item("fiber_gloves")), "軽量補修が成功する");
            var w = repaired.get(ItemProperties.WEAR);
            check(w != null && w.value() == 0.0 && w.maximum() == expected,
                    "補修後の上限が期待値と一致: expected=" + expected + " actual=" + w);
            gloves = repaired;
        }

        // 2. 標準衣類補修（遺物 work_jacket、破断状態 200/200 ＋ salvaged_cloth ＋ cordage -> 0/180）
        ItemStack jacket = RelicContent.item("work_jacket").getDefaultInstance();
        jacket.set(ItemProperties.WEAR, ItemProperties.Wear.of(200, 200));
        ItemStack repairedJacket = craft2x2(player, jacket,
                RelicContent.item("salvaged_cloth").getDefaultInstance(),
                PrimitiveContent.item("cordage").getDefaultInstance());
        check(repairedJacket.is(RelicContent.item("work_jacket")), "遺物作業上着の標準補修が成功する");
        var jw = repairedJacket.get(ItemProperties.WEAR);
        check(jw != null && jw.value() == 0.0 && jw.maximum() == 180.0, "作業上着の補修後上限が180になる");

        // 3. cartridge_respirator 2x2組立（乾燥必須）
        ItemStack wetMask = ArmoryContent.item("cloth_dust_mask").getDefaultInstance();
        wetMask.set(NatureProperties.MOISTURE, 0.1);
        check(craft2x2(player, wetMask,
                RelicContent.item("filter_cartridge").getDefaultInstance(),
                RelicContent.item("seal_ring").getDefaultInstance(),
                PrimitiveContent.item("cordage").getDefaultInstance()).isEmpty(),
                "湿潤マスクでのカートリッジ式マスク組立は拒否される");

        ItemStack respirator = craft2x2(player,
                ArmoryContent.item("cloth_dust_mask").getDefaultInstance(),
                RelicContent.item("filter_cartridge").getDefaultInstance(),
                RelicContent.item("seal_ring").getDefaultInstance(),
                PrimitiveContent.item("cordage").getDefaultInstance());
        check(respirator.is(ArmoryContent.item("cartridge_respirator")), "カートリッジ式マスクを2x2組立できる");

        // 4. cartridge_respirator は布補修の対象外、カートリッジ交換で上限低下なく 0/240 へ復帰
        respirator.set(ItemProperties.WEAR, ItemProperties.Wear.of(240, 240));
        check(craft2x2(player, respirator.copy(),
                PrimitiveContent.item("cordage").getDefaultInstance(),
                PrimitiveContent.item("cordage").getDefaultInstance()).isEmpty(),
                "カートリッジ式マスクは布補修の対象外");
        ItemStack refreshed = craft2x2(player, respirator, RelicContent.item("filter_cartridge").getDefaultInstance());
        check(refreshed.is(ArmoryContent.item("cartridge_respirator")), "カートリッジ交換が成功する");
        var rw = refreshed.get(ItemProperties.WEAR);
        check(rw != null && rw.value() == 0.0 && rw.maximum() == 240.0, "カートリッジ交換は上限低下なく0/240へ復帰");

        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierArmory.MOD_ID)
    public static void creativeTabToolsHasArmoryItemsInSlotOrder(GameTestHelper helper) {
        var params = new CreativeModeTab.ItemDisplayParameters(
                FeatureFlags.VANILLA_SET, true, helper.getLevel().registryAccess());
        var tools = CoreCreativeTab.TOOLS.get();
        tools.buildContents(params);
        List<Item> items = tools.getDisplayItems().stream().map(ItemStack::getItem).toList();
        check(new HashSet<>(items).size() == items.size(), "toolsタブに重複アイテムがない");

        int glovesIndex = items.indexOf(RelicContent.item("protective_gloves"));
        int medicalIndex = items.indexOf(RelicContent.item("medical_supplies"));
        check(glovesIndex >= 0 && medicalIndex > glovesIndex, "遺物手袋の直後〜医薬品の間にarmory枠がある");

        List<String> actualArmory = items.subList(glovesIndex + 1, medicalIndex).stream()
                .map(item -> BuiltInRegistries.ITEM.getKey(item).getPath()).toList();
        check(actualArmory.equals(ArmoryContent.ORDERED_IDS),
                "toolsタブのarmory整列順不一致: " + actualArmory);

        helper.succeed();
    }

    private static ServerPlayer fakePlayer(GameTestHelper helper, String name) {
        var player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), name));
        player.setGameMode(GameType.SURVIVAL);
        player.getInventory().clearContent();
        player.setShiftKeyDown(false);
        return player;
    }

    private static ItemStack craft2x2(ServerPlayer player, ItemStack... inputs) {
        var menu = player.inventoryMenu;
        for (int i = 1; i <= 4; i++) menu.getSlot(i).set(ItemStack.EMPTY);
        menu.setCarried(ItemStack.EMPTY);
        for (int i = 0; i < inputs.length; i++) menu.getSlot(i + 1).set(inputs[i]);
        menu.slotsChanged(menu.getCraftSlots());
        ItemStack preview = menu.getSlot(0).getItem();
        if (preview.isEmpty()) {
            for (int i = 1; i <= 4; i++) menu.getSlot(i).set(ItemStack.EMPTY);
            return ItemStack.EMPTY;
        }
        menu.clicked(0, 0, ClickType.PICKUP, player);
        ItemStack crafted = menu.getCarried().copy();
        menu.setCarried(ItemStack.EMPTY);
        for (int i = 1; i <= 4; i++) menu.getSlot(i).set(ItemStack.EMPTY);
        return crafted;
    }

    private static void selectRecipe(GameTestHelper helper, KnappingSurfaceEntity table, ServerPlayer player, ResourceLocation target) {
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setShiftKeyDown(true);
        for (int i = 0; i < 200; i++) {
            String selected = table.saveWithoutMetadata(helper.getLevel().registryAccess()).getString("selected");
            if (selected.equals(target.toString())) break;
            useTable(helper, table, player, Direction.UP);
        }
        player.setShiftKeyDown(false);
        String actual = table.saveWithoutMetadata(helper.getLevel().registryAccess()).getString("selected");
        check(actual.equals(target.toString()), "レシピ選択失敗: expected=" + target + " actual=" + actual);
    }

    private static void useTable(GameTestHelper helper, KnappingSurfaceEntity table, ServerPlayer player, Direction face) {
        player.gameMode.useItemOn(player, helper.getLevel(), player.getMainHandItem(), InteractionHand.MAIN_HAND,
                new BlockHitResult(table.getBlockPos().getCenter(), face, table.getBlockPos(), false));
    }

    private static boolean isTableActive(GameTestHelper helper, KnappingSurfaceEntity table) {
        return table.saveWithoutMetadata(helper.getLevel().registryAccess()).getCompound("processing").contains("recipe");
    }

    private static void setTime(GameTestHelper helper, long time) {
        helper.getLevel().getServer().getWorldData().overworldData().setGameTime(time);
    }

    private static void advance(GameTestHelper helper, KnappingSurfaceEntity table, int ticks) {
        setTime(helper, helper.getLevel().getGameTime() + ticks);
        table.work();
    }

    private static int countInInventory(ServerPlayer player, Item item) {
        int count = 0;
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    private static ItemStack findInInventory(ServerPlayer player, Item item) {
        for (ItemStack stack : player.getInventory().items) {
            if (stack.is(item)) return stack;
        }
        return ItemStack.EMPTY;
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
