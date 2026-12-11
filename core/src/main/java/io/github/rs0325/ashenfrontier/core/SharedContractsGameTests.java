package io.github.rs0325.ashenfrontier.core;

import com.mojang.authlib.GameProfile;
import io.github.rs0325.ashenfrontier.core.environment.EnvironmentSample;
import io.github.rs0325.ashenfrontier.core.environment.ForcedDraftQuery;
import io.github.rs0325.ashenfrontier.core.logistics.LogisticsEndpoint;
import io.github.rs0325.ashenfrontier.core.recipe.CommonRecipe;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingData;
import io.github.rs0325.ashenfrontier.core.recipe.ProcessingStation;
import io.github.rs0325.ashenfrontier.core.recipe.RecipeConditions;
import io.github.rs0325.ashenfrontier.core.research.ResearchManager;
import io.github.rs0325.ashenfrontier.core.research.ResearchProgress;
import io.github.rs0325.ashenfrontier.core.team.TeamData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

@GameTestHolder(AshenFrontierCore.MOD_ID)
@PrefixGameTestTemplate(false)
public final class SharedContractsGameTests {
    private static final ResourceLocation TEST_TYPE = AshenFrontierCore.id("game_test_processing");
    private static final ResourceLocation TEST_FACILITY = AshenFrontierCore.id("test_unmanned_mill");

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void environmentSampleWindVectorIsBackwardCompatible(GameTestHelper helper) {
        EnvironmentSample legacy = new EnvironmentSample(
                100, 200, 24000, 293.15, 101325.0, 0.5, 0.0, 100.0, Optional.empty(), false, true);
        helper.assertTrue(legacy.windXMps() == 0.0 && legacy.windZMps() == 0.0, "既存コンストラクタは風ベクトル0.0委譲");

        EnvironmentSample windy = new EnvironmentSample(
                100, 200, 24000, 293.15, 101325.0, 0.5, 0.0, 100.0, Optional.empty(), false, true, 4.5, -3.2);
        helper.assertTrue(windy.windXMps() == 4.5 && windy.windZMps() == -3.2, "風ベクトル保持");

        boolean rejected = false;
        try {
            new EnvironmentSample(100, 200, 24000, 293.15, 101325.0, 0.5, 0.0, 100.0, Optional.empty(), false, true, Double.NaN, 0.0);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        helper.assertTrue(rejected, "NaN風速を拒否");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void unmannedProcessingStationVerifiesOperatorTeamResearch(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer player = FakePlayerFactory.get(level, new GameProfile(UUID.randomUUID(), "UnmannedOp"));
        TeamData.Team team = TeamData.get(level.getServer()).ensurePersonalTeam(player);
        UUID teamUuid = ResearchManager.teamUuid(player).orElseThrow();

        ResourceLocation reqResearch = AshenFrontierCore.id("test_unmanned_research_" + UUID.randomUUID().toString().substring(0, 8));
        ResourceLocation recipeId = AshenFrontierCore.id("test_unmanned_batch_" + UUID.randomUUID().toString().substring(0, 8));
        var conditions = new RecipeConditions(
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of(100.0),
                Optional.empty(), Optional.of(TEST_FACILITY), Optional.of(reqResearch)
        );
        var proc = new ProcessingData(List.of(new ProcessingData.Input(0, 1, false)), Optional.empty(), 0, 0, List.of(), false);
        var recipe = new CommonRecipe(TEST_TYPE, List.of(Ingredient.of(Items.STICK)), List.of(new ItemStack(Items.STRING)), conditions, proc);

        var existing = new ArrayList<>(level.getRecipeManager().getRecipes());
        existing.add(new RecipeHolder<>(recipeId, recipe));
        level.getRecipeManager().replaceRecipes(existing);

        ProcessingStation station = new ProcessingStation(1, 1, 1.0);
        station.setInput(level, 0, new ItemStack(Items.STICK, 2));

        // 研究未解放・operatorTeamId空では拒否されること
        helper.assertTrue(!station.start(level, Optional.empty(), recipeId, TEST_FACILITY, Optional.empty()),
                "operatorTeamId未指定では研究付きレシピを開始できないこと");
        helper.assertTrue(!station.start(level, Optional.of(teamUuid), recipeId, TEST_FACILITY, Optional.empty()),
                "研究未解放チームでは開始できないこと");

        // チーム研究解放後に無人開始・稼働中連続補充(addInput)・完了・搬出できること
        ResearchProgress.get(level.getServer()).unlock(team.id(), reqResearch.toString());
        helper.assertTrue(station.start(level, Optional.of(teamUuid), recipeId, TEST_FACILITY, Optional.empty()),
                "研究解放チームで無人startが成功すること");
        helper.assertTrue(station.advance(level, Optional.of(teamUuid), TEST_FACILITY, Optional.empty(), 50.0),
                "無人advanceが成功すること");
        helper.assertTrue(station.addInput(level, 0, new ItemStack(Items.STICK, 3), false).isEmpty(),
                "稼働中の同種原料補充addInputが成功すること");
        helper.assertTrue(station.active() && station.input(0).getCount() == 5,
                "addInputで進行中バッチが取り消されず個数が増えること");
        helper.assertTrue(station.advance(level, Optional.of(teamUuid), TEST_FACILITY, Optional.empty(), 50.0),
                "補充後も引き続きadvanceが成功すること");
        helper.assertTrue(station.finish(level, Optional.of(teamUuid), TEST_FACILITY, Optional.empty()),
                "無人finishが成功すること");
        ItemStack out = station.takeOutput(level, 0, 1);
        helper.assertTrue(out.is(Items.STRING) && out.getCount() == 1, "無人takeOutputで完成品を取得できること");
        helper.assertTrue(station.input(0).getCount() == 4, "1個消費されて残り4個が次バッチ用に残ること");
        helper.assertTrue(team.id().equals(teamUuid.toString()), "チームUUIDが一致すること");
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void forcedDraftQuerySumsAdjacentAirflow(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos hearthPos = helper.absolutePos(new BlockPos(2, 2, 2));
        helper.assertTrue(ForcedDraftQuery.queryAirflow(level, hearthPos) == 0.0, "未接続時は送風量0.0");

        Consumer<ForcedDraftQuery> listener = event -> {
            if (event.level() == level && event.position().equals(hearthPos)) {
                event.addAirflow(0.015);
            }
        };
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            double flow = ForcedDraftQuery.queryAirflow(level, hearthPos);
            helper.assertTrue(Math.abs(flow - 0.015) < 1e-9, "強制送風量が集計されること");
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void logisticsEndpointAdapterLookupWorksWithoutCapabilities(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        BlockPos pos = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlock(pos, Blocks.BARREL.defaultBlockState(), 3);

        try (AutoCloseable handle = LogisticsEndpoint.Registry.registerAdapter(BarrelBlockEntity.class, barrel -> new LogisticsEndpoint() {
            @Override
            public ItemStack insert(ServerLevel lvl, Direction side, ItemStack stack, boolean simulate) {
                if (stack.isEmpty()) return ItemStack.EMPTY;
                if (!simulate) barrel.setItem(0, stack.copy());
                return ItemStack.EMPTY;
            }

            @Override
            public ItemStack extract(ServerLevel lvl, Direction side, int maxCount, boolean simulate) {
                ItemStack s = barrel.getItem(0);
                if (s.isEmpty()) return ItemStack.EMPTY;
                return simulate ? s.copyWithCount(Math.min(maxCount, s.getCount())) : s.split(maxCount);
            }
        })) {
            var found = LogisticsEndpoint.Registry.find(level, pos, Direction.UP);
            helper.assertTrue(found.isPresent(), "登録済みアダプタでLogisticsEndpointを取得できること");
            helper.assertTrue(found.get().insert(level, Direction.UP, new ItemStack(Items.STICK, 3), false).isEmpty(), "搬入成功");
            ItemStack extracted = found.get().extract(level, Direction.DOWN, 2, false);
            helper.assertTrue(extracted.is(Items.STICK) && extracted.getCount() == 2, "搬出成功");
        }
        helper.assertTrue(LogisticsEndpoint.Registry.find(level, pos, Direction.UP).isEmpty(),
                "close後はテスト用アダプタが解除され共有レジストリを汚染しないこと");
        helper.succeed();
    }
}
