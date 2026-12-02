package io.github.rs0325.ashenfrontier.core.catalog;

import com.mojang.authlib.GameProfile;
import com.google.gson.JsonParser;
import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(AshenFrontierCore.MOD_ID)
@PrefixGameTestTemplate(false)
public final class RebarMeshGameTests {
    static final List<String> IDS = List.of("exposed_rebar_mesh", "corroded_rebar_mesh",
            "spalled_reinforced_concrete_mesh", "severely_spalled_reinforced_concrete_mesh");

    @GameTest(template = "empty", templateNamespace = AshenFrontierCore.MOD_ID)
    public static void cagesKeepHolesCoverAndCachedShapesInEveryDirection(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var pos = helper.absolutePos(new BlockPos(2, 2, 2));
        var player = new FakePlayer(level, new GameProfile(UUID.randomUUID(), "rebar-contact"));
        int states = 0;
        for (String id : IDS) {
            var block = (RuinBlock) RelicContent.block(id);
            var geometry = block.geometry;
            int concrete = geometry.rebarFrom == 2 ? 2 : 0;
            int budget = concrete == 0 ? 12 : 14;
            helper.assertTrue(geometry.boxes.length <= budget && !(RelicContent.block(id) instanceof EntityBlock),
                    "box予算または非BE契約が不正: " + id);
            for (var direction : Direction.Plane.HORIZONTAL) {
                var boxes = geometry.oriented(direction);
                helper.assertTrue(boxes == geometry.oriented(direction), "回転座標を再計算した: " + id);
                for (int i = 0; i < boxes.length; i++) {
                    int[] b = boxes[i];
                    for (int axis = 0; axis < 3; axis++) {
                        helper.assertTrue(0 <= b[axis] && b[axis] < b[axis+3] && b[axis+3] <= 16,
                                "1B包絡の外または空box: " + id);
                        if (concrete == 2 && i >= concrete)
                            helper.assertTrue(b[axis] >= 2 && b[axis+3] <= 14, "被り2/16Bを侵した: " + id);
                    }
                    if (i >= concrete) {
                        int thin = 0;
                        for (int axis = 0; axis < 3; axis++) if (b[axis+3]-b[axis] == 2) thin++;
                        helper.assertTrue(thin == 2, "鉄筋の厚さが2/16Bでない: " + id);
                    }
                    for (int j = 0; j < i; j++) {
                        int[] other = boxes[j];
                        helper.assertTrue(!(b[0] < other[3] && other[0] < b[3] && b[1] < other[4]
                                && other[1] < b[4] && b[2] < other[5] && other[2] < b[5]),
                                "boxの重なり・RCへの鉄筋突き抜け: " + id);
                    }
                }
                var state = block.defaultBlockState().setValue(HorizontalDirectionalBlock.FACING, direction);
                var selected = state.getShape(level, pos);
                helper.assertTrue(selected == state.getShape(level, pos) && selected == state.getCollisionShape(level, pos),
                        "選択/衝突のキャッシュを共有していない: " + id);
                helper.assertTrue(!Shapes.joinIsNotEmpty(selected, Block.box(7,7,7,9,9,9), BooleanOp.AND),
                        "中心の穴に不可視衝突がある: " + id);
                helper.assertTrue(!state.isRandomlyTicking(), "毎tick劣化を追加した: " + id);
                player.setHealth(20);
                state.entityInside(level, pos, player);
                helper.assertTrue(player.getHealth() == 20, "鉄筋への接触傷害がある: " + id);
                String model = id + (direction == Direction.NORTH ? "" : "_" + direction.getName());
                try (var reader = new InputStreamReader(RebarMeshGameTests.class.getResourceAsStream(
                        "/assets/ashen_frontier/models/block/" + model + ".json"), StandardCharsets.UTF_8)) {
                    var data = JsonParser.parseReader(reader).getAsJsonObject();
                    int quads = 0;
                    for (var element : data.getAsJsonArray("elements"))
                        quads += element.getAsJsonObject().getAsJsonObject("faces").size();
                    helper.assertTrue(data.get("render_type").getAsString().equals("minecraft:cutout")
                            && quads < budget*6, "cutoutまたは埋没面除去が不正: " + model);
                    AshenFrontierCore.LOGGER.info("V2_MESH id={} facing={} boxes={} quads={} cached_boxes=true cached_shape=true",
                            id, direction, boxes.length, quads);
                }
                states++;
            }
        }
        AshenFrontierCore.LOGGER.info("V2_GEOMETRY states={} cached_rotations=16 cached_shapes=16 cover=2/16 holes=16", states);
        helper.succeed();
    }
}
