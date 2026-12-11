package io.github.rs0325.ashenfrontier.dev;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Arrays;
import java.util.List;

@GameTestHolder("ashen_frontier_dev_check")
@PrefixGameTestTemplate(false)
public final class AllModulesLoadGameTest {
    private static final Logger LOGGER = LoggerFactory.getLogger(AllModulesLoadGameTest.class);

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void allModulesLoaded(GameTestHelper helper) {
        String raw = System.getProperty("ashen_frontier.expectedMods", "");
        List<String> expected = Arrays.stream(raw.split(","))
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .toList();
        if (expected.isEmpty()) {
            helper.fail("ashen_frontier.expectedMods が指定されていません");
            return;
        }
        List<String> missing = expected.stream()
                .filter(id -> !ModList.get().isLoaded(id))
                .toList();
        if (!missing.isEmpty()) {
            helper.fail("未読み込みのモジュールがあります: " + missing);
            return;
        }
        LOGGER.info("全モジュール読み込み確認完了 ({}件): {}", expected.size(), expected);
        helper.succeed();
    }
}
