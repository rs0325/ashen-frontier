package io.github.rs0325.ashenfrontier.armory;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.core.ItemProperties;
import io.github.rs0325.ashenfrontier.core.MaterialData;
import io.github.rs0325.ashenfrontier.core.catalog.CoreCreativeTab;
import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import io.github.rs0325.ashenfrontier.core.catalog.NatureProperties;
import io.github.rs0325.ashenfrontier.core.catalog.RelicContent;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProfile;
import io.github.rs0325.ashenfrontier.core.equipment.EquipmentProtection;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipment;
import io.github.rs0325.ashenfrontier.core.equipment.HandEquipmentAction;
import io.netty.buffer.Unpooled;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.network.connection.ConnectionType;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.primitive.KnappingSurfaceEntity;
import io.github.rs0325.ashenfrontier.primitive.PrimitiveContent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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

        var maskRecipe = (CommonRecipe) helper.getLevel().getRecipeManager()
                .byKey(AshenFrontierCore.id("armory/cloth_dust_mask")).orElseThrow().value();
        boolean hasDryLine = maskRecipe.processing().displayLines().stream()
                .anyMatch(c -> c.getContents() instanceof TranslatableContents tc
                        && tc.getKey().equals("recipe.ashen_frontier.dry_inputs_required"));
        check(hasDryLine, "乾燥素材必須の表示行がProcessingData.displayLinesに含まれる");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierArmory.MOD_ID)
    public static void handsRightClickEquipSwapAndSaveReload(GameTestHelper helper) {
        ServerPlayer player = fakePlayer(helper, "armory_hands");
        ItemStack fiberGloves = ArmoryContent.item("fiber_gloves").getDefaultInstance();
        player.setItemInHand(InteractionHand.MAIN_HAND, fiberGloves);

        var firstUse = player.getMainHandItem().use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        check(firstUse.getResult().consumesAction(), "繊維の手袋の右クリック装着が成功する");
        check(HandEquipment.get(player).is(ArmoryContent.item("fiber_gloves")), "HANDS枠に繊維の手袋が装着される");
        check(player.getMainHandItem().isEmpty(), "装着後のメインハンドは空になる");

        ItemStack relicGloves = RelicContent.item("protective_gloves").getDefaultInstance();
        relicGloves.set(ItemProperties.WEAR, ItemProperties.Wear.of(42, 240));
        player.setItemInHand(InteractionHand.MAIN_HAND, relicGloves);
        var swapUse = player.getMainHandItem().use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        check(swapUse.getResult().consumesAction(), "保護手袋の右クリック交換が成功する");
        check(HandEquipment.get(player).is(RelicContent.item("protective_gloves")), "HANDS枠が保護手袋へ切り替わる");
        check(player.getMainHandItem().is(ArmoryContent.item("fiber_gloves")), "元の繊維の手袋がメインハンドへ戻る");

        player.setItemInHand(InteractionHand.MAIN_HAND, RelicContent.item("work_jacket").getDefaultInstance());
        var jacketUse = player.getMainHandItem().use(helper.getLevel(), player, InteractionHand.MAIN_HAND);
        check(jacketUse.getResult().consumesAction()
                && player.getItemBySlot(EquipmentSlot.CHEST).is(RelicContent.item("work_jacket")),
                "作業上着の右クリック装着が成功する");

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
    public static void handsDeathDropsCloneAndZeroVanillaArmorValue(GameTestHelper helper) {
        var keepRule = helper.getLevel().getGameRules().getRule(GameRules.RULE_KEEPINVENTORY);
        boolean previousKeep = keepRule.get();
        try {
            ServerPlayer player = fakePlayer(helper, "armory_death");
            player.setItemSlot(EquipmentSlot.HEAD, ArmoryContent.item("padded_hood").getDefaultInstance());
            player.setItemSlot(EquipmentSlot.CHEST, ArmoryContent.item("padded_work_coat").getDefaultInstance());
            player.setItemSlot(EquipmentSlot.LEGS, ArmoryContent.item("padded_trousers").getDefaultInstance());
            player.setItemSlot(EquipmentSlot.FEET, ArmoryContent.item("fiber_boots").getDefaultInstance());
            check(player.getArmorValue() == 0, "4部位装着してもバニラ防具値は0のまま");

            // 1. keepInventory=false で死亡ドロップ：HANDS装備がドロップへ移り空になる
            keepRule.set(false, helper.getLevel().getServer());
            HandEquipment.set(player, RelicContent.item("protective_gloves").getDefaultInstance());
            List<ItemEntity> drops = new ArrayList<>();
            NeoForge.EVENT_BUS.post(new LivingDropsEvent(player, player.damageSources().generic(), drops, false));
            check(drops.stream().anyMatch(e -> e.getItem().is(RelicContent.item("protective_gloves"))),
                    "死亡時LivingDropsEventでHANDS装備がドロップへ追加される");
            check(HandEquipment.get(player).isEmpty(), "死亡ドロップ後にHANDS枠が空になる");

            // 2. keepInventory=true で死亡ドロップ：ドロップせず保持
            keepRule.set(true, helper.getLevel().getServer());
            HandEquipment.set(player, ArmoryContent.item("fiber_gloves").getDefaultInstance());
            List<ItemEntity> keepDrops = new ArrayList<>();
            NeoForge.EVENT_BUS.post(new LivingDropsEvent(player, player.damageSources().generic(), keepDrops, false));
            check(keepDrops.isEmpty() && HandEquipment.get(player).is(ArmoryContent.item("fiber_gloves")),
                    "keepInventory=true では死亡ドロップせず保持される");

            // 3. PlayerEvent.Clone（非死亡、死亡+keepInventory=false、死亡+keepInventory=true）
            ServerPlayer cloneSameDim = fakePlayer(helper, "armory_clone_portal");
            keepRule.set(false, helper.getLevel().getServer());
            NeoForge.EVENT_BUS.post(new PlayerEvent.Clone(cloneSameDim, player, false));
            check(HandEquipment.get(cloneSameDim).is(ArmoryContent.item("fiber_gloves")),
                    "非死亡CloneではHANDS装備が引き継がれる");

            ServerPlayer cloneDeathNoKeep = fakePlayer(helper, "armory_clone_death");
            NeoForge.EVENT_BUS.post(new PlayerEvent.Clone(cloneDeathNoKeep, player, true));
            check(HandEquipment.get(cloneDeathNoKeep).isEmpty(),
                    "keepInventory=false の死亡CloneではHANDS装備を引き継がない");

            keepRule.set(true, helper.getLevel().getServer());
            ServerPlayer cloneDeathKeep = fakePlayer(helper, "armory_clone_keep");
            NeoForge.EVENT_BUS.post(new PlayerEvent.Clone(cloneDeathKeep, player, true));
            check(HandEquipment.get(cloneDeathKeep).is(ArmoryContent.item("fiber_gloves")),
                    "keepInventory=true の死亡CloneではHANDS装備を引き継ぐ");
        } finally {
            keepRule.set(previousKeep, helper.getLevel().getServer());
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierArmory.MOD_ID)
    public static void legacyTwoSlotKnappingSurfaceLoadsAndCraftsDustMaskWithoutCrash(GameTestHelper helper) {
        long startTime = helper.getLevel().getGameTime();
        ServerPlayer player = fakePlayer(helper, "armory_legacy_table");
        try {
            BlockPos tablePos = helper.absolutePos(TABLE);
            player.moveTo(tablePos.getX() + 0.5, tablePos.getY() + 1.0, tablePos.getZ() + 0.5);
            helper.getLevel().addNewPlayer(player);
            helper.getLevel().setBlockAndUpdate(tablePos, PrimitiveContent.SURFACE.get().defaultBlockState());
            KnappingSurfaceEntity table = (KnappingSurfaceEntity) helper.getLevel().getBlockEntity(tablePos);
            check(table != null, "台石BlockEntityが生成される");

            // 旧保存（出力2スロット）を復元しても5スロットへ拡張され、例外なく cloth_dust_mask を製作できる
            CompoundTag legacyTag = table.saveWithoutMetadata(helper.getLevel().registryAccess());
            legacyTag.put("processing", new ProcessingStation(4, 2, 4).save(helper.getLevel().registryAccess()));
            table.loadWithComponents(legacyTag, helper.getLevel().registryAccess());

            selectRecipe(helper, table, player, AshenFrontierCore.id("armory/cloth_dust_mask"));
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("stone_flake").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("fiber_cloth").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("cordage").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.UP);
            check(isTableActive(helper, table), "旧2スロット保存復元後もマスク製作を開始できる");
            advance(helper, table, 15 * 20);
            check(!isTableActive(helper, table), "旧2スロット保存復元後も例外なく完了する");
            useTable(helper, table, player, Direction.UP);
            check(countInInventory(player, ArmoryContent.item("cloth_dust_mask")) == 4, "マスク4枚を回収");
            check(countInInventory(player, PrimitiveContent.item("tinder")) == 1, "火口1個を回収");
        } finally {
            setTime(helper, startTime);
            player.discard();
        }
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
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("stone_flake").getDefaultInstance());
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

            // 2. t0/fiberworking 解放後、出力スロット0に既存品が残っていても fiber_tunic 製作で t0/protective_clothing が解放される
            player.getInventory().clearContent();
            player.setItemInHand(InteractionHand.MAIN_HAND, NatureContent.item("plant_fiber").getDefaultInstance());
            ResearchManager.report(player, AshenFrontierCore.id("primitive_observation"), "fiber");
            ResearchManager.report(player, AshenFrontierCore.id("primitive_crafting"), "cordage");
            check(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/fiberworking")), "前提研究 t0/fiberworking が解放済み");
            ResearchManager.report(player, AshenFrontierCore.id("primitive_crafting"), "fiber_cloth");

            // 先に fiber_gloves を1個製作して出力スロット0に残す
            selectRecipe(helper, table, player, AshenFrontierCore.id("armory/fiber_gloves"));
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("stone_flake").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(PrimitiveContent.item("cordage"), 4));
            player.setShiftKeyDown(true);
            useTable(helper, table, player, Direction.UP);
            player.setShiftKeyDown(false);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.UP);
            advance(helper, table, 15 * 20);

            // 出力スロット0に手袋を残したまま fiber_tunic を製作 → 研究解放されること
            selectRecipe(helper, table, player, AshenFrontierCore.id("armory/fiber_tunic"));
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("fiber_cloth").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, PrimitiveContent.item("cordage").getDefaultInstance());
            useTable(helper, table, player, Direction.UP);
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.UP);
            // 既存出力回収が先に来るため、回収で主手へ入った手袋を退避してから空手右クリックで開始する
            if (!isTableActive(helper, table)) {
                player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                useTable(helper, table, player, Direction.UP);
            }
            check(isTableActive(helper, table), "繊維の上衣製作を開始できる");
            advance(helper, table, 25 * 20);
            check(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/protective_clothing")),
                    "基本衣類製作で t0/protective_clothing が解放される");
            useTable(helper, table, player, Direction.UP);

            // 3. 放射性汚染付きの摩耗自製衣類を解体 → 誤装着せず、火口4個へ放射能が継承される
            ItemStack wornTunic = findInInventory(player, ArmoryContent.item("fiber_tunic"));
            check(!wornTunic.isEmpty(), "繊維の上衣を回収済み");
            wornTunic.set(ItemProperties.WEAR, ItemProperties.Wear.of(96, 96));
            wornTunic.set(ItemProperties.RADIOACTIVITY, ItemProperties.Radioactivity.of("cs137", 10.0, helper.getLevel().getGameTime()));
            selectRecipe(helper, table, player, AshenFrontierCore.id("armory/dismantle_fiber_tunic"));
            player.setItemInHand(InteractionHand.MAIN_HAND, wornTunic.copy());
            useTable(helper, table, player, Direction.UP);
            check(player.getItemBySlot(EquipmentSlot.CHEST).isEmpty(), "台石への投入時に上衣を誤装着しない");
            player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            useTable(helper, table, player, Direction.UP);
            advance(helper, table, 10 * 20);
            player.getInventory().clearContent();
            useTable(helper, table, player, Direction.UP);
            ItemStack dismantledTinder = findInInventory(player, PrimitiveContent.item("tinder"));
            check(countInInventory(player, PrimitiveContent.item("tinder")) == 4, "繊維の上衣(0.8kg)解体で火口4個を得る");
            check(dismantledTinder.has(ItemProperties.RADIOACTIVITY), "解体で放射能コンポーネントが消滅せず継承される");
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
        check(craft2x2(player, gloves.copy(),
                PrimitiveContent.item("cordage").getDefaultInstance(),
                PrimitiveContent.item("cordage").getDefaultInstance()).isEmpty(),
                "新品の手袋は補修対象外");

        gloves.set(ItemProperties.WEAR, ItemProperties.Wear.of(80, 96));
        ItemStack wetCordage = PrimitiveContent.item("cordage").getDefaultInstance();
        wetCordage.set(NatureProperties.MOISTURE, 0.1);
        check(craft2x2(player, gloves.copy(), wetCordage, PrimitiveContent.item("cordage").getDefaultInstance()).isEmpty(),
                "湿潤な補修材は拒否される");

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

        // 3. cartridge_respirator 2x2組立：前提研究 t0/fiberworking 未解放時は拒否される
        check(!ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/fiberworking")), "初期状態ではt0/fiberworking未解放");
        check(craft2x2(player,
                ArmoryContent.item("cloth_dust_mask").getDefaultInstance(),
                RelicContent.item("filter_cartridge").getDefaultInstance(),
                RelicContent.item("seal_ring").getDefaultInstance(),
                PrimitiveContent.item("cordage").getDefaultInstance()).isEmpty(),
                "t0/fiberworking 未解放ではカートリッジ式マスクを2x2組立できない");

        // t0/fiberworking 解放後：湿潤マスクは拒否、乾燥マスク（汚染付き）は成功＋汚染継承
        player.setItemInHand(InteractionHand.MAIN_HAND, NatureContent.item("plant_fiber").getDefaultInstance());
        ResearchManager.report(player, AshenFrontierCore.id("primitive_observation"), "fiber");
        ResearchManager.report(player, AshenFrontierCore.id("primitive_crafting"), "cordage");
        check(ResearchManager.isUnlocked(player, AshenFrontierCore.id("t0/fiberworking")), "t0/fiberworking 解放済み");

        ItemStack wetMask = ArmoryContent.item("cloth_dust_mask").getDefaultInstance();
        wetMask.set(NatureProperties.MOISTURE, 0.1);
        check(craft2x2(player, wetMask,
                RelicContent.item("filter_cartridge").getDefaultInstance(),
                RelicContent.item("seal_ring").getDefaultInstance(),
                PrimitiveContent.item("cordage").getDefaultInstance()).isEmpty(),
                "湿潤マスクでのカートリッジ式マスク組立は拒否される");

        ItemStack contaminatedMask = ArmoryContent.item("cloth_dust_mask").getDefaultInstance();
        contaminatedMask.set(ItemProperties.CONTAMINATION, ItemProperties.Contamination.of(Map.of("lead", 0.0001)));
        ItemStack respirator = craft2x2(player,
                contaminatedMask,
                RelicContent.item("filter_cartridge").getDefaultInstance(),
                RelicContent.item("seal_ring").getDefaultInstance(),
                PrimitiveContent.item("cordage").getDefaultInstance());
        check(respirator.is(ArmoryContent.item("cartridge_respirator")), "研究解放後にカートリッジ式マスクを2x2組立できる");
        check(respirator.has(ItemProperties.CONTAMINATION), "2x2組立でも汚染コンポーネントが継承される");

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

    @GameTest(template = "empty", templateNamespace = AshenFrontierArmory.MOD_ID)
    public static void handEquipmentActionEquipSwapUnequipFullRejectAndSync(GameTestHelper helper) {
        var level = helper.getLevel();
        // パケット STREAM_CODEC 往復確認（装着スロット・取り外しスロット）
        for (int slot : new int[]{0, 12, 40, HandEquipmentAction.UNEQUIP_SLOT}) {
            var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE);
            HandEquipmentAction original = new HandEquipmentAction(slot);
            HandEquipmentAction.STREAM_CODEC.encode(buf, original);
            HandEquipmentAction decoded = HandEquipmentAction.STREAM_CODEC.decode(buf);
            check(original.equals(decoded), "HandEquipmentAction STREAM_CODEC 往復一致: slot=" + slot);
        }

        ServerPlayer player = fakePlayer(helper, "armory_hand_action");
        // 1. 非手袋アイテム・不正スロットはサーバー側で拒否される
        player.getInventory().setItem(0, RelicContent.item("work_jacket").getDefaultInstance());
        player.getInventory().setItem(1, new ItemStack(Items.STICK));
        check(HandEquipmentAction.apply(player, 0) == HandEquipmentAction.ActionResult.REJECTED_INVALID,
                "胴装備（非手袋）のHANDS装着要求は拒否される");
        check(HandEquipmentAction.apply(player, 1) == HandEquipmentAction.ActionResult.REJECTED_INVALID,
                "バニラアイテムのHANDS装着要求は拒否される");
        check(HandEquipmentAction.apply(player, -2) == HandEquipmentAction.ActionResult.REJECTED_INVALID,
                "不正な負スロット番号は拒否される");
        check(HandEquipmentAction.apply(player, 99) == HandEquipmentAction.ActionResult.REJECTED_INVALID,
                "範囲外スロット番号は拒否される");
        check(HandEquipment.get(player).isEmpty(), "拒否後にHANDS枠は空のまま");

        // 2. インベントリ内手袋のサーバー権威装着と防護サマリ反映
        player.getInventory().setItem(2, ArmoryContent.item("fiber_gloves").getDefaultInstance());
        check(HandEquipmentAction.apply(player, 2) == HandEquipmentAction.ActionResult.EQUIPPED,
                "インベントリ内手袋の装着が成功する");
        check(HandEquipment.get(player).is(ArmoryContent.item("fiber_gloves")), "HANDS枠へ繊維の手袋が装着される");
        check(player.getInventory().getItem(2).isEmpty(), "装着元スロットが空になる");
        EquipmentProtection afterEquip = EquipmentProtection.fromPlayer(player);
        check(Math.abs(afterEquip.handContactReduction() - 0.60) < 1e-6, "手接触感染軽減60%が反映される");
        check(Math.abs(afterEquip.totalClo(false) - 1.03) < 1e-6, "常着1.00 + 繊維手袋0.03 = 1.03 clo");

        // 3. インベントリ満杯時の取り外し拒否（アイテム保全）
        for (int i = 0; i < player.getInventory().items.size(); i++) {
            player.getInventory().setItem(i, new ItemStack(Items.COBBLESTONE, 1));
        }
        check(HandEquipmentAction.apply(player, HandEquipmentAction.UNEQUIP_SLOT) == HandEquipmentAction.ActionResult.REJECTED_FULL,
                "インベントリ満杯時の取り外しは拒否される");
        check(HandEquipment.get(player).is(ArmoryContent.item("fiber_gloves")),
                "満杯拒否時にHANDS装備が消失せず保持される");

        // 4. インベントリ満杯時でも別手袋との交換は安全に成立しアイテム消失しない
        ItemStack relicGloves = RelicContent.item("protective_gloves").getDefaultInstance();
        relicGloves.set(ItemProperties.WEAR, ItemProperties.Wear.of(180, 240)); // 75%損耗（性能50%）
        player.getInventory().setItem(5, relicGloves);
        check(HandEquipmentAction.apply(player, 5) == HandEquipmentAction.ActionResult.SWAPPED,
                "満杯時でも別手袋との交換が成功する");
        check(HandEquipment.get(player).is(RelicContent.item("protective_gloves")), "HANDS枠が保護手袋へ切り替わる");
        check(player.getInventory().getItem(5).is(ArmoryContent.item("fiber_gloves")),
                "元の繊維の手袋が交換元スロットへ安全に戻る");
        EquipmentProtection wornProtection = EquipmentProtection.fromPlayer(player);
        check(Math.abs(wornProtection.handContactReduction() - 0.45) < 1e-6,
                "75%損耗の保護手袋は手接触軽減が50%の45%へ低下する");

        // 5. 空き枠を作ってからの取り外し成功
        player.getInventory().setItem(0, ItemStack.EMPTY);
        check(HandEquipmentAction.apply(player, HandEquipmentAction.UNEQUIP_SLOT) == HandEquipmentAction.ActionResult.UNEQUIPPED,
                "空き枠があれば取り外しが成功する");
        check(HandEquipment.get(player).isEmpty(), "取り外し後にHANDS枠が空になる");
        check(player.getInventory().getItem(0).is(RelicContent.item("protective_gloves")),
                "取り外した保護手袋が空き枠へ戻る");
        EquipmentProtection afterUnequip = EquipmentProtection.fromPlayer(player);
        check(Math.abs(afterUnequip.totalClo(false) - 1.00) < 1e-6 && afterUnequip.handContactReduction() == 0.0,
                "取り外し後は常着1.00 clo・手接触軽減0%へ戻る");

        // 6. オフハンド（SLOT_OFFHAND=40）からの装着および交換
        int offhandSlot = Inventory.SLOT_OFFHAND;
        player.getInventory().setItem(offhandSlot, ArmoryContent.item("fiber_gloves").getDefaultInstance());
        check(HandEquipmentAction.apply(player, offhandSlot) == HandEquipmentAction.ActionResult.EQUIPPED,
                "オフハンドの手袋装着が成功する");
        check(HandEquipment.get(player).is(ArmoryContent.item("fiber_gloves"))
                && player.getInventory().getItem(offhandSlot).isEmpty(),
                "オフハンド装着後はHANDS枠に入りオフハンドは空になる");

        player.getInventory().setItem(offhandSlot, RelicContent.item("protective_gloves").getDefaultInstance());
        check(HandEquipmentAction.apply(player, offhandSlot) == HandEquipmentAction.ActionResult.SWAPPED,
                "オフハンドの手袋との交換が成功する");
        check(HandEquipment.get(player).is(RelicContent.item("protective_gloves"))
                && player.getInventory().getItem(offhandSlot).is(ArmoryContent.item("fiber_gloves")),
                "オフハンド交換後に元の手袋がオフハンドへ戻る");

        // 7. 複数スタック手袋（コマンド等）装着時は1個だけ消費して残りを維持
        HandEquipment.clear(player);
        ItemStack stackedGloves = ArmoryContent.item("fiber_gloves").getDefaultInstance();
        stackedGloves.setCount(2);
        player.getInventory().setItem(3, stackedGloves);
        check(HandEquipmentAction.apply(player, 3) == HandEquipmentAction.ActionResult.EQUIPPED,
                "複数スタック手袋の装着が成功する");
        check(HandEquipment.get(player).is(ArmoryContent.item("fiber_gloves"))
                && player.getInventory().getItem(3).getCount() == 1,
                "複数スタック手袋は1個だけ装着され残り1個が維持される");

        // 8. スペクテイター・死亡中はサーバー側で拒否される
        player.setGameMode(GameType.SPECTATOR);
        check(HandEquipmentAction.apply(player, HandEquipmentAction.UNEQUIP_SLOT) == HandEquipmentAction.ActionResult.REJECTED_INVALID,
                "スペクテイター中の取り外し要求は拒否される");
        check(HandEquipmentAction.apply(player, 3) == HandEquipmentAction.ActionResult.REJECTED_INVALID,
                "スペクテイター中の交換要求は拒否される");
        player.setGameMode(GameType.SURVIVAL);

        player.setHealth(0.0f);
        check(HandEquipmentAction.apply(player, HandEquipmentAction.UNEQUIP_SLOT) == HandEquipmentAction.ActionResult.REJECTED_INVALID,
                "死亡中（!isAlive）の取り外し要求は拒否される");
        check(HandEquipmentAction.apply(player, 3) == HandEquipmentAction.ActionResult.REJECTED_INVALID,
                "死亡中（!isAlive）の交換要求は拒否される");
        check(HandEquipment.get(player).is(ArmoryContent.item("fiber_gloves")),
                "拒否後もHANDS枠の手袋が保持される");

        helper.succeed();
    }

    private static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }
}
