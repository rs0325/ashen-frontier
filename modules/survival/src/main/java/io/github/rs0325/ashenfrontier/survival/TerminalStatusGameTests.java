package io.github.rs0325.ashenfrontier.survival;

import io.github.rs0325.ashenfrontier.core.terminal.TerminalStatusRegistry;
import io.netty.buffer.Unpooled;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.connection.ConnectionType;

import java.lang.reflect.RecordComponent;

@GameTestHolder(AshenFrontierSurvival.MOD_ID)
@PrefixGameTestTemplate(false)
public final class TerminalStatusGameTests {
    @GameTest(template = "empty", templateNamespace = AshenFrontierSurvival.MOD_ID)
    public static void physiologyUpdateCodecPrivacyStatusSummaryAndFaintReload(GameTestHelper helper) {
        // 未測定の精密数値フィールドがパケット・表示モデルに混入していないことを構造検査
        for (RecordComponent c : PhysiologyUpdate.class.getRecordComponents()) {
            String n = c.getName().toLowerCase();
            helper.assertTrue(!n.contains("kelvin") && !n.contains("ppm") && !n.contains("sv") && !n.contains("bq"),
                    "未測定の精密数値フィールドがパケットに混入: " + c.getName());
            helper.assertTrue(c.getType() != double.class && c.getType() != float.class,
                    "パケットに浮動小数精密数値を含めない: " + c.getName());
        }
        for (RecordComponent c : TerminalStatusRegistry.HealthSummary.class.getRecordComponents()) {
            String n = c.getName().toLowerCase();
            helper.assertTrue(!n.contains("kelvin") && !n.contains("ppm") && !n.contains("sv") && !n.contains("bq"),
                    "未測定の精密数値フィールドが表示モデルに混入: " + c.getName());
        }

        var level = helper.getLevel();
        Body body = new Body();
        body.injury = 50.0;
        body.wet = 0.25;
        body.exhausted = true;
        Physiology.refresh(body);

        Exposure.State exposure = new Exposure.State();
        exposure.stages[0] = 3;
        exposure.stages[3] = 2;
        exposure.unassessedReasons = 1;
        exposure.approximate = true;

        Infection.State infection = new Infection.State();
        infection.track(Infection.Type.ENTERIC).phase = Infection.Phase.INCUBATING;
        infection.track(Infection.Type.WOUND).phase = Infection.Phase.ACTIVE;
        infection.washRemainingGameSeconds = 5000.0;
        infection.bandageRemainingGameSeconds = 5000.0;
        Infection.refresh(infection, true);

        PhysiologyUpdate original = PhysiologyUpdate.snapshot(body, exposure, infection, true, false);
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), level.registryAccess(), ConnectionType.NEOFORGE);
        PhysiologyUpdate.CODEC.encode(buf, original);
        PhysiologyUpdate decoded = PhysiologyUpdate.CODEC.decode(buf);

        helper.assertTrue(original.equals(decoded), "PhysiologyUpdate STREAM_CODEC 往復一致");
        helper.assertTrue(!decoded.enabled(), "physiologyEffects=false 維持");
        helper.assertTrue(decoded.pending(), "pending 維持");
        helper.assertTrue(decoded.exhausted(), "exhausted 維持");
        helper.assertTrue(decoded.heavyInjury(), "heavyInjury 維持");
        helper.assertTrue(decoded.washed() && decoded.bandaged(), "washed/bandaged 維持");
        helper.assertTrue(decoded.wet(), "wet 維持");
        helper.assertTrue(decoded.unassessed() && decoded.approximate(), "unassessed/approximate 維持");
        helper.assertTrue(decoded.stage(17) == 0, "潜伏感染は0");
        helper.assertTrue(decoded.stage(18) > 0, "発症感染は非ゼロ");

        // 共通マッパー（Dist非依存）で端末表示モデルへ変換
        var summary = SurvivalStatusMapper.toHealthSummary(decoded);
        helper.assertTrue(summary.available(), "HealthSummary available");
        helper.assertTrue(!summary.enabled() && summary.pending(), "OFF/pending フラグ維持");
        helper.assertTrue(summary.unassessed() && summary.approximate(), "unassessed/approximate フラグ維持");
        helper.assertTrue(summary.heavyInjury() && summary.washed() && summary.bandaged() && summary.wet(), "重傷・処置・雨濡れフラグ維持");
        helper.assertTrue(summary.entries().size() == 18, "基本13+曝露4+発症感染1=18件");
        helper.assertTrue(summary.entries().stream().noneMatch(e -> e.id() == 17), "潜伏中の感染は一覧に表示しない");
        helper.assertTrue(summary.entries().stream().anyMatch(e -> e.id() == 18 && e.stage() > 0), "発症中の感染は一覧に表示する");

        // 気絶復帰・保存復元後も感染・重傷・曝露フラグが端末同期用スナップショットへ維持されること
        PhysiologyData data = new PhysiologyData();
        data.body.injury = 50.0;
        Physiology.refresh(data.body);
        data.exposure.unassessedReasons = 1;
        data.infection.track(Infection.Type.WOUND).phase = Infection.Phase.ACTIVE;
        data.infection.washRemainingGameSeconds = 5000.0;
        data.infection.bandageRemainingGameSeconds = 5000.0;
        Infection.refresh(data.infection, true);

        var serializer = new PhysiologyAttachment();
        var tag = serializer.write(data, level.registryAccess());
        PhysiologyData restored = serializer.read(null, tag, level.registryAccess());
        restored.prepareFainting();
        PhysiologyUpdate afterFaint = PhysiologyUpdate.snapshot(restored.body, restored.exposure, restored.infection, false, true);
        helper.assertTrue(afterFaint.heavyInjury(), "気絶復帰・復元後も重傷維持");
        helper.assertTrue(afterFaint.stage(18) > 0, "気絶復帰・復元後も発症中感染維持");
        helper.assertTrue(afterFaint.unassessed(), "気絶復帰・復元後も未評価フラグ維持");
        helper.succeed();
    }
}
