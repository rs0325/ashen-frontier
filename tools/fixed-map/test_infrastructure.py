"""D5が残鉱そのものと初期採取面の空間を区別して保護することを検査する。"""
import copy
import json
import math
import unittest
from unittest.mock import patch

import numpy as np

from generate import ROOT, MAP_RESOURCES
from generate_infrastructure import (artificial_axes, merge_cell, mine_rooms, oil_seals, put_walkway, retain_native_spurs,
                                     surface_fixtures, surface_sections, rock_sections, verify_connections, verify_corridors, verify_protection,
                                     verify_reachability, verify_recovery, verify_m26_coast, walkway_sections, verify_sightlines, verify_room_sightlines, verify_walkways, verify_water)
from generate_earth_003_rock_surface import ALLOWED_ROCK_SLABS, RockSurfacePolicy, apply_rock_surface


class InfrastructureTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.original = json.loads((ROOT/MAP_RESOURCES/"earth_002"/"underground.json").read_text(encoding="utf-8"))

    def test_all_region_controls_bound_the_actual_raster_including_agriculture_industry(self):
        from PIL import Image
        from generate_infrastructure import regional_raster, verify_region_boundaries
        source = json.loads((ROOT/"tools/fixed-map/input/earth_002/infrastructure.json").read_text(encoding="utf8"))
        land = np.array(Image.open(ROOT/"tools/fixed-map/input/land.png")) == 1
        original = np.array(Image.open(ROOT/MAP_RESOURCES/"earth_002/region.png"))
        current = regional_raster(original, land, source)
        self.assertEqual(7, len(verify_region_boundaries(current, land, source)))
        self.assertEqual(2, int(current[(-7680+16384)//16, (-4560+16384)//16]))
        broken = current.copy()
        broken[(-7680+16384)//16, (-4560+16384)//16] = 5
        with self.assertRaisesRegex(ValueError, "地域2/5.*回廊外"):
            verify_region_boundaries(broken, land, source)

    def test_excavation_rejects_new_pillars_and_plates_but_keeps_existing_natural_rock(self):
        from generate_infrastructure import verify_excavation_rocks
        underground = dict(d4=dict(columns=[], palette=[]))
        ground = lambda x, z: (12, 0, 0)
        for remnant in ({(0, 0)}, {(0, 0), (1, 0)}):
            cells = {(x, y, z): "minecraft:air" for x in range(-3, 5) for z in range(-3, 4)
                     for y in range(2, 5) if (x, z) not in remnant}
            with self.assertRaisesRegex(ValueError, "細柱・薄板"):
                verify_excavation_rocks(underground, cells, ground)
            cells.update({(x, y, z): "minecraft:air" for x, z in remnant for y in range(2, 5)})
            self.assertEqual([], verify_excavation_rocks(underground, cells, ground))
        # 斜めの太い壁の短い階段状の角は、切り離された細柱と区別する。
        corner = {(x, y, z): "minecraft:air" for x in range(-4, 5) for z in range(-4, 5)
                  for y in range(2, 5) if x > -1 or z > -1}
        self.assertEqual([], verify_excavation_rocks(underground, corner, ground))
        fin = {(x, y, z): "minecraft:air" for x in range(-4, 7) for z in range(-4, 5)
               for y in range(2, 5) if x >= 0 and not (z == 0 and x <= 4)}
        with self.assertRaisesRegex(ValueError, "細柱・薄板"):
            verify_excavation_rocks(underground, fin, ground)
        natural = lambda x, z: (5 if (x, z) == (0, 0) else 0, 0, 0)
        cells = {(1, y, 0): "minecraft:air" for y in range(2, 5)}
        self.assertEqual([], verify_excavation_rocks(underground, cells, natural))

    def test_sight_does_not_round_a_24_point_23_block_ray_down_to_24(self):
        underground = dict(d4=dict(columns=[], palette=[]))
        source = dict(walkways=[dict(id="test", kind="underground")])
        point = [-3543, -4345, 55]
        eye = np.array([-3542, 57.62, -4344])
        direction = np.array([-.8910065241883679, -.125, -.45399049973954664])
        cells = {tuple(np.floor(eye+direction*d).astype(int)): "minecraft:air"
                 for d in np.arange(0, 24.22958191, .001)}
        with self.assertRaisesRegex(ValueError, "実視線.*24B"):
            verify_sightlines(source, [dict(id="test", points_x_z_y=[point])], underground,
                              cells, lambda x, z: (100, 0, 0), {})
        sampled = {tuple(np.floor(eye+direction*d).astype(int)) for d in np.arange(.25, 24.26, .25)}
        between = next(tuple(np.floor(eye+direction*d).astype(int))
                       for d in np.arange(8, 20, .001)
                       if tuple(np.floor(eye+direction*d).astype(int)) not in sampled)
        cells[between] = "minecraft:stone"
        self.assertLessEqual(verify_sightlines(source, [dict(id="test", points_x_z_y=[point])],
                                              underground, cells, lambda x, z: (100, 0, 0), {})[0]
                             ["maximum_artificial_sight_B"], 24)
        cells[between] = "minecraft:air"
        for key in list(cells):
            if key[2] <= -4355:
                del cells[key]
        self.assertLessEqual(verify_sightlines(source, [dict(id="test", points_x_z_y=[point])],
                                              underground, cells, lambda x, z: (100, 0, 0), {})[0]
                             ["maximum_artificial_sight_B"], 24)

    def test_room_corner_sight_is_checked_beyond_the_mine_spine(self):
        underground = dict(d4=dict(columns=[], palette=[]))
        room = dict(id="test", center_x_z_floor_y=[15, 6, 0], max_height_B=4,
                    plan_polygon_xz=[[0, 0], [30, 0], [30, 12], [0, 12]])
        source = dict(rooms={"M01": [room]}, walkways=[dict(id="spine", kind="underground")])
        cells = {}
        for x in range(31):
            for z in range(13):
                cells[x, 0, z] = "ashen_frontier:concrete_floor"
                for y in range(1, 5):
                    cells[x, y, z] = "minecraft:air"
        for z in range(2, 10):
            for y in range(1, 5):
                cells[14, y, z] = "minecraft:stone"
        ground = lambda x, z: (40, 0, 0)
        verify_sightlines(source, [dict(id="spine", points_x_z_y=[[4, 6, 0]])],
                          underground, cells, ground, {})
        with self.assertRaisesRegex(ValueError, "実視線.*24B"):
            verify_room_sightlines(source, underground, cells, ground)
        for z in range(13):
            for y in range(1, 5):
                cells[14, y, z] = "minecraft:stone"
        self.assertLessEqual(verify_room_sightlines(source, underground, cells, ground)[0]
                             ["maximum_artificial_sight_B"], 24)

    def test_diagonal_swept_rock_column_keeps_actual_roof_after_other_cuts(self):
        from generate_infrastructure import walkway_columns
        item = dict(id="diagonal", kind="surface", points=[[i, i, 0] for i in range(4)],
                    rock_passages=[dict(first_point=0, last_point=3, entry_transition_B=0, exit_transition_B=0)])
        cells = {}
        for x, z, floor, distance in walkway_columns(item["points"]):
            cells[x, 0, z] = "ashen_frontier:concrete_floor"
            for y in range(1, 21):
                cells[x, y, z] = "minecraft:air"
        underground = dict(d4=dict(columns=[], palette=[]))
        cells[0, 21, 2] = cells[0, 22, 2] = "minecraft:air"
        with patch("generate_infrastructure.verify_rock_cover"):
            self.assertEqual(12, verify_walkways(dict(walkways=[item]), underground, [], cells,
                                                lambda x, z: (32, 0, 0), {})[0]["rock_passages"][0]["minimum_roof_B"])
        with self.assertRaisesRegex(ValueError, "施工全幅.*12B"):
            verify_walkways(dict(walkways=[item]), underground, [], cells, lambda x, z: (32, 0, 0), {})

    def test_local_rock_passage_and_same_lines_upper_surface_remain_separate(self):
        points = [[x, 0, 10] for x in range(41)]
        points += [[40, z, 10+.5*(z//4)] for z in range(1, 161)]
        points += [[x, 160, 30] for x in range(39, -1, -1)]
        points += [[0, z, 30] for z in range(159, -1, -1)]
        item = dict(id="crossing", kind="surface", points=points,
                    floor_columns=[[0, 0, 9.5]],
                    rock_passages=[dict(first_point=0, last_point=40, entry_transition_B=0, exit_transition_B=0)])
        rock, pavement = rock_sections(item), surface_sections([item])
        self.assertEqual(9.5, rock[0, 0])
        self.assertEqual(30, pavement[0, 0])
        item["surface_floor_columns"] = [[0, 0, 30.5]]
        self.assertEqual(30.5, surface_sections([item])[0, 0])
        self.assertEqual(9.5, rock_sections(item)[0, 0])
        item["surface_floor_columns"] = []
        cells = {}
        put = lambda x, y, z, block: merge_cell(cells, (x, y, z), block)
        ground = lambda x, z: (30, 0, 0)
        # 回帰の対象は上下交差の断面。遠方の接続勾配は既存の実通行検査が扱う。
        for sections in ({(0, 0): pavement[0, 0]}, {(0, 0): rock[0, 0]}):
            put_walkway(item, ground, set(), put, sections=sections)
        self.assertEqual("ashen_frontier:concrete_floor", cells[0, 30, 0])
        self.assertEqual("ashen_frontier:concrete_slab", cells[0, 10, 0])
        self.assertEqual("minecraft:air", cells[0, 11, 0])
        self.assertNotIn((0, 20, 0), cells)
        item["fixed_start"] = item["fixed_end"] = True
        item["floor_columns"] = []
        rock, pavement = rock_sections(item), surface_sections([item])
        cells.clear()
        for layer in (rock, pavement):
            for (x, z), floor in layer.items():
                support = math.ceil(floor)
                merge_cell(cells, (x, support, z),
                           "ashen_frontier:concrete_slab" if floor % 1 else "ashen_frontier:concrete_floor")
                for y in range(support+1, support+4):
                    merge_cell(cells, (x, y, z), "minecraft:air")
        proof = verify_walkways(dict(walkways=[item]), dict(d4=dict(columns=[], palette=[])), [],
                                cells, lambda x, z: (50, 0, 0), pavement)[0]
        self.assertEqual([0, 0, 10], proof["points_x_z_y"][0])
        self.assertEqual([0, 0, 30], proof["points_x_z_y"][-1])

    def test_local_rock_passage_keeps_both_portals_and_actual_interior_roof(self):
        item = dict(id="local", kind="surface", fixed_start=True, fixed_end=True,
                    points=[[x, 0, 10] for x in range(121)],
                    rock_passages=[dict(first_point=0, last_point=120,
                                        entry_transition_B=20, exit_transition_B=20)])
        ground = lambda x, z: (12 if x < 10 or x > 110 else 30, 0, 0)
        cells, pavement = {}, surface_sections([item])
        put_walkway(item, ground, set(), lambda x, y, z, b: merge_cell(cells, (x, y, z), b),
                    sections={**pavement, **rock_sections(item)})
        source, underground = dict(walkways=[item]), dict(d4=dict(columns=[], palette=[]))
        proof = verify_walkways(source, underground, [], cells, ground, pavement)[0]
        self.assertEqual(120, proof["rock_passages"][0]["length_B"])
        self.assertGreaterEqual(proof["rock_passages"][0]["minimum_roof_B"], 12)
        self.assertLess(proof["rock_passages"][0]["entry_transition_used_B"], 20)
        self.assertLess(proof["rock_passages"][0]["exit_transition_used_B"], 20)
        self.assertNotIn((60, 20, 0), cells)
        item["fixed_start"] = item["fixed_end"] = False
        for x in range(8):
            for z in (0, 1):
                cells[x, 11, z] = "ashen_frontier:concrete_slab"
        with self.assertRaisesRegex(ValueError, "踏面|通行"):
            verify_walkways(source, underground, [], cells, ground, pavement)
        for x in range(8):
            for z in (0, 1):
                cells[x, 11, z] = "minecraft:air"
        item["fixed_start"] = item["fixed_end"] = True
        self.assertEqual((0, 120), (proof["rock_passages"][0]["first_point"],
                                    proof["rock_passages"][0]["last_point"]))
        for y in range(25, 31):
            cells[60, y, 0] = "minecraft:air"
        with self.assertRaisesRegex(ValueError, "実覆い"):
            verify_walkways(source, underground, [], cells, ground, pavement)
        for y in range(25, 31):
            del cells[60, y, 0]
        with self.assertRaisesRegex(ValueError, "水域下"):
            put_walkway(item, lambda x, z: (30, 2 if x == 60 else 0, 0), set(),
                        lambda *args: None, sections=rock_sections(item))
        item["rock_passages"][0]["exit_transition_B"] = 0
        with self.assertRaisesRegex(ValueError, "覆い"):
            verify_walkways(source, underground, [], cells, ground, pavement)
        item["rock_passages"][0]["exit_transition_B"] = 49
        with self.assertRaisesRegex(ValueError, "開口上限"):
            put_walkway(item, ground, set(), lambda *args: None, sections=pavement)

        tiny = dict(id="tiny", kind="surface", fixed_start=True, fixed_end=True,
                    points=[[0, 0, 10], [1, 0, 10]],
                    rock_passages=[dict(first_point=0, last_point=1,
                                        entry_transition_B=.4, exit_transition_B=.4)])
        tiny_ground = lambda x, z: (12, 0, 0)
        tiny_cells = {}
        put_walkway(tiny, tiny_ground, set(),
                    lambda x, y, z, block: merge_cell(tiny_cells, (x, y, z), block),
                    sections=rock_sections(tiny))
        with self.assertRaisesRegex(ValueError, "内部覆い"):
            verify_walkways(dict(walkways=[tiny]), underground, [], tiny_cells, tiny_ground, {})

    def test_local_rock_floor_does_not_lower_a_crossing_surface_road(self):
        tunnel = dict(id="local", kind="surface", fixed_start=True, fixed_end=True,
                      points=[[x, 0, 10] for x in range(121)],
                      rock_passages=[dict(first_point=0, last_point=120,
                                          entry_transition_B=20, exit_transition_B=20)])
        road = dict(id="above", kind="surface", fixed_start=True, fixed_end=True,
                    points=[[60, z, 30] for z in range(-5, 6)])
        paths = [tunnel, road]
        ground = lambda x, z: (12 if x < 10 or x > 110 else 30, 0, 0)
        pavement, cells = surface_sections(paths), {}
        self.assertEqual(30, pavement[60, 0])
        for item in paths:
            sections = {key: pavement[key] for key in walkway_sections(item["points"]) if key in pavement}
            sections.update(rock_sections(item))
            put_walkway(item, ground, set(), lambda x, y, z, b: merge_cell(cells, (x, y, z), b),
                        sections=sections)
        proof = verify_walkways(dict(walkways=paths), dict(d4=dict(columns=[], palette=[])),
                                [], cells, ground, pavement)
        self.assertEqual([120, 10], [row["length_B"] for row in proof])
        self.assertEqual("ashen_frontier:concrete_floor", cells[60, 30, 0])
        self.assertEqual("minecraft:air", cells[60, 12, 0])

    def test_local_rock_passages_share_the_existing_line_length_budget(self):
        item = dict(id="existing", kind="surface", points=[[x, 0, 10] for x in range(402)],
                    rock_passages=[dict(first_point=0, last_point=170, entry_transition_B=20, exit_transition_B=20),
                                   dict(first_point=200, last_point=370, entry_transition_B=20, exit_transition_B=20)])
        with self.assertRaisesRegex(ValueError, "320B"):
            put_walkway(item, lambda x, z: (30, 0, 0), set(), lambda *args: None, sections={})

    def test_diagonal_paving_cannot_spill_an_unused_corner_outside_the_corridor(self):
        item = dict(id="edge", kind="surface", fixed_start=True, fixed_end=True,
                    points=[[-1, 0, 10], [0, 1, 10]], corridors=[[0, 0, 12, 5, 3]])
        with self.assertRaisesRegex(ValueError, "1B列.*回廊"):
            verify_corridors(dict(walkways=[item]))
        item["points"] = [[-1, 0, 10], [0, 0, 10], [0, 1, 10]]
        verify_corridors(dict(walkways=[item]))
        ground = lambda x, z: (10, 0, 0)
        cells, pavement = {}, surface_sections([item])
        put_walkway(item, ground, set(), lambda x, y, z, b: merge_cell(cells, (x, y, z), b),
                    sections=pavement)
        verify_walkways(dict(walkways=[item]), dict(d4=dict(columns=[], palette=[])),
                        [], cells, ground, pavement)

    def test_surface_half_floor_columns_keep_the_full_width_inside_cut_fill(self):
        item = dict(id="edge", kind="surface", fixed_start=True, fixed_end=True,
                    points=[[0, 0, 10.5], [0, 1, 10.5], [0, 2, 10.5]])
        ground = lambda x, z: (4 if x == 0 else 5, 0, 0)
        cells = {}
        put = lambda x, y, z, block: merge_cell(cells, (x, y, z), block)
        with self.assertRaisesRegex(ValueError, "6B"):
            put_walkway(item, ground, set(), put, sections=surface_sections([item]))
        item["floor_columns"] = [[0, z, 10] for z in range(4)]
        cells.clear()
        pavement = surface_sections([item])
        put_walkway(item, ground, set(), put, sections=pavement)
        proof = verify_walkways(dict(walkways=[item]), {"d4": {"columns": [], "palette": []}},
                                [], cells, ground, pavement)
        self.assertEqual([0, 0, 10.5], proof[0]["points_x_z_y"][0])
        self.assertEqual([0, 2, 10.5], proof[0]["points_x_z_y"][-1])
        self.assertEqual(10, pavement[0, 1])
        self.assertEqual(10.5, pavement[1, 1])

    def test_diagonal_passage_needs_the_full_swept_corners(self):
        item = dict(id="diagonal", kind="underground", fixed_start=True, fixed_end=True,
                    points=[[0, 0, 10], [1, 1, 10], [2, 2, 10], [3, 2, 10], [4, 2, 10]])
        cells = {}
        ground = lambda x, z: (30, 0, 0)
        put_walkway(item, ground, set(), lambda x, y, z, block: merge_cell(cells, (x, y, z), block))
        source = dict(walkways=[item])
        underground = {"d4": {"columns": [], "palette": []}}
        proof = verify_walkways(source, underground, [], cells, ground, {})
        self.assertEqual([4, 2, 10], proof[0]["points_x_z_y"][-1])
        for x, z in ((0, 2), (2, 0)):
            for y in range(10, 14):
                cells.pop((x, y, z), None)
        with self.assertRaisesRegex(ValueError, "2B|連続"):
            verify_walkways(source, underground, [], cells, ground, {})

    def test_residual_ore_and_exposed_headroom_are_both_protected(self):
        doc = copy.deepcopy(self.original)
        doc["d5"] = {"schema_version": 1, "palette": ["minecraft:air", "ashen_frontier:concrete_floor"], "columns": []}
        verify_protection(doc)
        deposit = next(d for d in doc["deposits"] if d["id"] == "mining_copper")
        column = deposit["ore_columns"][0]
        y = column["ys"][0]
        doc["d5"]["columns"] = [{"x": column["x"], "z": column["z"], "runs": [y, y, 0]}]
        with self.assertRaisesRegex(ValueError, "残鉱N"):
            verify_protection(doc)
        # 初回の1B経路候補が露頭の直上へ実際に置いていた支持床。
        doc["d5"]["columns"] = [{"x": -8399, "z": -10036, "runs": [214, 214, 1]}]
        with self.assertRaisesRegex(ValueError, "初期露頭"):
            verify_protection(doc)

    def test_m14_rooms_keep_the_approved_east_end_closed(self):
        source = json.loads((ROOT/"tools/fixed-map/input/earth_002/infrastructure.json").read_text(encoding="utf-8"))
        geology = json.loads((ROOT/"tools/fixed-map/input/earth_002/geology.json").read_text(encoding="utf-8"))
        source["rooms"] = {"M14": source["rooms"]["M14"]}
        cells = {}
        def put(x, y, z, state, room=False):
            cells[x, y, z] = state
        records = mine_rooms(source, geology, lambda x, z: (400, 0, 0), put)
        self.assertTrue(cells)
        self.assertEqual(["M14-C6", "M14-C7"], [r["id"] for r in records if not r["open"]])
        from layout_contract import inside
        for room in source["rooms"]["M14"][5:]:
            self.assertFalse(any(inside(room["plan_polygon_xz"], x+.5, z+.5) for x, y, z in cells))

    def test_m26_land_detour_does_not_cut_the_coast(self):
        def ground(x, z):
            return (62, 1, 1) if x <= 0 else (70, 0, 0)
        item = dict(id="branch-M26", kind="surface", points=[[10, 0, 69], [10, 1, 69]])
        with self.assertRaisesRegex(ValueError, "海岸12B"):
            verify_m26_coast(ground, walkway_sections(item["points"]))
        item["points"] = [[14, 0, 69], [14, 1, 69]]
        verify_m26_coast(ground, walkway_sections(item["points"]))

    def test_c4_bridge_keeps_water_and_underdeck_gap_open(self):
        # 承認済みC-4横断：水面162、支持床168.5、湿潤部12B。
        cells = {}
        def put(x, y, z, state):
            cells[x, y, z] = state
        def ground(x, z):
            return (160, 2, 2) if 0 <= z < 12 else (168, 0, 0)
        put_walkway(dict(id="C-4-bridge", kind="surface",
                         points=[[0, z, 168.5] for z in range(-2, 14)]),
                    ground, set(), put)
        for z in range(12):
            for x in (0, 1):
                self.assertNotIn((x, 162, z), cells)
                self.assertNotIn((x, 163, z), cells)
                self.assertEqual("ashen_frontier:corroded_steel_floor", cells[x, 168, z])
                self.assertEqual("ashen_frontier:concrete_slab", cells[x, 169, z])
                for y in (170, 171, 172):
                    self.assertEqual("minecraft:air", cells[x, y, z])
        verify_water(cells, ground)
        cells.clear()
        put_walkway(dict(id="low-bridge", kind="surface", points=[[0, z, 163] for z in range(-2, 14)]),
                    ground, set(), put)
        for z in range(12):
            for x in (0, 1):
                self.assertEqual("ashen_frontier:corroded_steel_floor", cells[x, 163, z])
        verify_water(cells, ground)
        cells[0, 162, 0] = "minecraft:air"
        with self.assertRaisesRegex(ValueError, "水柱"):
            verify_water(cells, ground)

    def test_vertical_crossing_preserves_both_passage_floors(self):
        source = dict(underground=[
            dict(id="city_metro", axis_x_z_floor_y=[[0, 0, 10], [4, 0, 10]],
                 walk_width_B=[3, 3], headroom_B=[3, 3]),
            dict(id="industry_utility", axis_x_z_floor_y=[[0, 0, 13], [4, 0, 13]],
                 walk_width_B=[3, 3], headroom_B=[3, 3])])
        tile = ([-2, -2, 8, 3], np.full((5, 10), 100), np.zeros((5, 10)), np.zeros((5, 10)))
        cells = {}
        def put(x, y, z, state):
            merge_cell(cells, (x, y, z), state)
        with patch("generate_infrastructure.articulated_axis", side_effect=lambda item: item["axis_x_z_floor_y"]):
            artificial_axes(source, dict(city=tile, industry=tile), put)
        for floor in (10, 13):
            self.assertEqual("ashen_frontier:concrete_floor", cells[2, floor, 0])
        for y in (11, 12, 14, 15, 16):
            self.assertEqual("minecraft:air", cells[2, y, 0])

    def test_single_decline_keeps_both_levels_at_a_crossing(self):
        xz = ([(x, 0) for x in range(9)]+[(8, z) for z in range(1, 9)]
              +[(x, 8) for x in range(7, -1, -1)]+[(0, z) for z in range(7, -1, -1)])
        item = dict(id="stacked-decline", kind="underground",
                    points=[[x, z, 10+.5*(i//4)] for i, (x, z) in enumerate(xz)])
        cells = {}
        put_walkway(item, lambda x, z: (100, 0, 0), set(),
                    lambda x, y, z, state: merge_cell(cells, (x, y, z), state))
        self.assertEqual("ashen_frontier:concrete_floor", cells[0, 10, 0])
        self.assertEqual("ashen_frontier:concrete_floor", cells[0, 14, 0])
        self.assertEqual("minecraft:air", cells[0, 12, 0])

    def test_two_block_corner_keeps_actual_step_spacing(self):
        # N-0の最初の上り。高い床を重ねると内側の角で段差が近づいた区間。
        points = [[-6672, -8209, 105.5], [-6671, -8209, 105.5], [-6670, -8209, 105.5],
                  [-6670, -8210, 105.5], [-6670, -8211, 106], [-6669, -8211, 106],
                  [-6669, -8212, 106], [-6668, -8212, 106], [-6667, -8212, 106.5],
                  [-6667, -8213, 106.5], [-6666, -8213, 106.5], [-6665, -8213, 106.5],
                  [-6665, -8214, 107], [-6665, -8215, 107], [-6664, -8215, 107],
                  [-6663, -8215, 107], [-6662, -8215, 107.5], [-6661, -8215, 107.5],
                  [-6661, -8216, 107.5], [-6660, -8216, 107.5], [-6660, -8217, 108]]
        item = dict(id="N-0-corner", kind="surface", points=points)
        pavement = surface_sections([item])
        pieces = [dict(kind="surface", points=points[:5]), dict(kind="surface", points=points[4:])]
        self.assertEqual(pavement, surface_sections(pieces))
        cells = {}
        def ground(x, z):
            return 107, 0, 0
        def put(x, y, z, state):
            merge_cell(cells, (x, y, z), state)
        put_walkway(item, ground, set(), put, sections=pavement)
        result = verify_walkways(dict(walkways=[item]), dict(d4=dict(columns=[], palette=[])),
                                 [], cells, ground, pavement)
        self.assertEqual("N-0-corner", result[0]["id"])

    def test_sealed_well_stays_above_ground_and_does_not_block_the_path(self):
        source = dict(well_exteriors=[dict(mine_id="W30", body_xz=[0, 0])],
                      rail_exterior=dict(near_xz=[20, 20]),
                      walkways=[dict(kind="surface", points=[[-4, 0, 90], [-3, 0, 90]])])
        cells = {}
        def put(x, y, z, state):
            cells[x, y, z] = state
        fixtures, wells = surface_fixtures(source, lambda x, z: (90, 0, 0), put)
        self.assertTrue(wells[0]["sealed"])
        self.assertTrue(all(y >= 90 for x, y, z in cells))
        self.assertEqual("ashen_frontier:corroded_steel_floor", cells[0, 92, 0])
        self.assertEqual(2, len(fixtures))
        source["walkways"] = [dict(kind="surface", points=[[0, 0, 90]])]
        with self.assertRaisesRegex(ValueError, "必須踏面"):
            surface_fixtures(source, lambda x, z: (90, 0, 0), put)

    def test_step_spacing_is_not_reset_at_a_route_boundary(self):
        def check(second_step):
            paths = [dict(id="left", kind="surface", points=[[x, 0, 90 if x < 9 else 90.5] for x in range(11)]),
                     dict(id="right", kind="surface", points=[[x, 0, 90.5 if x < second_step else 91] for x in range(10, 21)])]
            source = dict(walkways=paths, route_paths=dict(N=["left", "right"]), access_paths={},
                          natural_cave_access=dict(paths=[]), deep_access=dict(paths=[]))
            cells = {}
            def put(x, y, z, block):
                merge_cell(cells, (x, y, z), block)
            ground = lambda x, z: (90, 0, 0)
            pavement = surface_sections(paths)
            put_walkway(dict(id="network", kind="surface", points=[]), ground, set(), put, sections=pavement)
            underground = dict(d4=dict(columns=[], palette=[]))
            walking = verify_walkways(source, underground, [], cells, ground, pavement)
            return verify_connections(source, underground, cells, ground, pavement, walking)
        with self.assertRaisesRegex(ValueError, "段差間隔4B"):
            check(12)
        self.assertEqual("route-N-join-0", check(13)[0]["id"])

    def test_surface_join_keeps_the_third_roads_shared_tread(self):
        paths = [dict(id="left", kind="surface", points=[[x, 0, 10] for x in range(-4, 1)]),
                 dict(id="right", kind="surface", points=[[0, z, 10] for z in range(5)]),
                 dict(id="junction", kind="surface", points=[[x, 1, 10] for x in range(-4, 0)])]
        source = dict(walkways=paths, route_paths=dict(T=["left", "right"]), access_paths={},
                      natural_cave_access=dict(paths=[]), deep_access=dict(paths=[]))
        ground = lambda x, z: (10, 0, 0)
        pavement = surface_sections(paths)
        cells = {}
        put_walkway(dict(id="network", kind="surface", points=[]), ground, set(),
                    lambda x, y, z, block: merge_cell(cells, (x, y, z), block), sections=pavement)
        for x in range(-4, 0):
            cells[x, 11, 0] = "minecraft:stone"
        underground = dict(d4=dict(columns=[], palette=[]))
        walking = verify_walkways(source, underground, [], cells, ground, pavement)
        proof = verify_connections(source, underground, cells, ground, pavement, walking)
        self.assertEqual("route-T-join-0", proof[0]["id"])
        with self.assertRaisesRegex(ValueError, "2B|連続"):
            verify_connections(source, underground, cells, ground, surface_sections(paths[:2]), walking)

    def test_recovery_landing_cannot_finish_one_block_short(self):
        item = dict(id="recovery", kind="surface", points=[[x, 0, 90] for x in range(9)])
        ground = lambda x, z: (90, 0, 0)
        pavement = surface_sections([item])
        cells = {}
        put_walkway(item, ground, set(), lambda x, y, z, block: merge_cell(cells, (x, y, z), block))
        underground = dict(d4=dict(columns=[], palette=[]))
        free = verify_walkways(dict(walkways=[item]), underground, [], cells, ground, pavement)[0]
        self.assertNotEqual([0, 0], free["points_x_z_y"][0][:2])
        self.assertNotEqual([8, 0], free["points_x_z_y"][-1][:2])
        item["fixed_start"] = True
        item["fixed_end"] = True
        fixed = verify_walkways(dict(walkways=[item]), underground, [], cells, ground, pavement)[0]
        self.assertEqual([0, 0], fixed["points_x_z_y"][0][:2])
        self.assertEqual([8, 0], fixed["points_x_z_y"][-1][:2])
        pavement.pop((9, 0))
        with self.assertRaisesRegex(ValueError, "最終の2B踏面"):
            verify_walkways(dict(walkways=[item]), underground, [], cells, ground, pavement)

    def test_step_phase_is_checked_on_the_composed_two_block_path(self):
        xz = [(0, 0), (1, 0), (2, 0), (2, 1), (2, 2), (1, 2), (0, 2)]
        xz += [(x, 2) for x in range(-1, -12, -1)]
        variants = [xz, [(x, 0) for x in range(18)]]
        for index, positions in enumerate(variants):
            points = [[x, z, 90 if i < 4 else 90.5 if i < 7 else 91]
                      for i, (x, z) in enumerate(positions)]
            item = dict(id="guide-phase", kind="surface", points=points, fixed_start=True, fixed_end=True)
            ground = lambda x, z: (90, 0, 0)
            pavement = surface_sections([item])
            cells = {}
            put_walkway(item, ground, set(),
                        lambda x, y, z, state: merge_cell(cells, (x, y, z), state), sections=pavement)
            if index == 0:
                proof = verify_walkways(dict(walkways=[item]), dict(d4=dict(columns=[], palette=[])),
                                        [], cells, ground, pavement)
                actual = proof[0]["points_x_z_y"]
                distance, last = 0., None
                for before, after in zip(actual, actual[1:]):
                    distance += np.linalg.norm(np.array(after[:2])-before[:2])
                    if before[2] != after[2]:
                        if last is not None:
                            self.assertGreaterEqual(distance-last, 4)
                        last = distance
            else:
                with self.assertRaisesRegex(ValueError, "段差間隔4B"):
                    verify_walkways(dict(walkways=[item]), dict(d4=dict(columns=[], palette=[])),
                                    [], cells, ground, pavement)
        with self.assertRaisesRegex(ValueError, "段差が0.5B"):
            put_walkway(dict(id="high-step", kind="surface", points=[[0, 0, 90], [1, 0, 91]]),
                        ground, set(), lambda *args: None)

    def test_fixed_surface_endpoint_keeps_its_authored_height(self):
        item = dict(id="fixed-height", kind="surface", fixed_start=True, fixed_end=True,
                    points=[[x, 0, 90] for x in range(5)])
        ground = lambda x, z: (89, 0, 0)
        underground = dict(d4=dict(columns=[], palette=[]))
        for floor in (90, 89.5):
            pavement = {point: floor for point in surface_sections([item])}
            cells = {}
            put_walkway(dict(id="network", kind="surface", points=[]), ground, set(),
                        lambda x, y, z, state: merge_cell(cells, (x, y, z), state), sections=pavement)
            if floor == 90:
                proof = verify_walkways(dict(walkways=[item]), underground, [], cells, ground, pavement)
                self.assertEqual([0, 0, 90], proof[0]["points_x_z_y"][0])
            else:
                with self.assertRaisesRegex(ValueError, "最終の2B踏面"):
                    verify_walkways(dict(walkways=[item]), underground, [], cells, ground, pavement)

    def test_fixed_surface_endpoint_does_not_exempt_cut_and_fill(self):
        for fixed in (False, True):
            for floor in (84, 96):
                item = dict(id="cut-fill", kind="surface", fixed_start=fixed, fixed_end=fixed,
                            points=[[0, 0, floor]])
                put_walkway(item, lambda x, z: (90, 0, 0), set(), lambda *args: None)
            for floor in (83, 97):
                item = dict(id="cut-fill", kind="surface", fixed_start=fixed, fixed_end=fixed,
                            points=[[0, 0, floor]])
                with self.assertRaisesRegex(ValueError, "切盛土が6B"):
                    put_walkway(item, lambda x, z: (90, 0, 0), set(), lambda *args: None)

    def test_flat_round_trip_does_not_count_as_step_spacing(self):
        points = [[x, 0, 90 if x < 8 else 90.5] for x in range(10)]
        points += [[9, z, 90.5] for z in range(-1, -7, -1)]
        points += [[x, -6, 90.5] for x in range(10, 18)]
        points += [[17, z, 90.5] for z in range(-7, -15, -1)]
        points += [[x, -14, 90.5] for x in range(16, 8, -1)]
        points += [[9, z, 90.5] for z in range(-13, 1)]
        points += [[x, 0, 91] for x in range(10, 21)]
        item = dict(id="round-trip", kind="surface", points=points, fixed_start=True, fixed_end=True)
        pavement = surface_sections([item])
        cells = {}
        ground = lambda x, z: (90, 0, 0)
        put_walkway(item, ground, set(), lambda x, y, z, state: merge_cell(cells, (x, y, z), state), sections=pavement)
        with self.assertRaisesRegex(ValueError, "段差間隔4B"):
            verify_walkways(dict(walkways=[item]), dict(d4=dict(columns=[], palette=[])),
                            [], cells, ground, pavement)

    @staticmethod
    def _reach_cycle(alternative):
        spawn, junction, end = (-1, 0, 10), (0, 0, 10.5), (0, -1, 11)
        cycle = ([junction]+[(0, z, 10.5) for z in range(1, 5)]
                 +[(x, 4, 10.5) for x in range(1, 5)]
                 +[(4, z, 10.5) for z in range(3, -1, -1)]
                 +[(x, 0, 10.5) for x in range(3, 0, -1)]+[junction])
        detour = ([spawn, (-2, 0, 10.5), (-3, 0, 10.5)]
                  +[(-3, z, 10.5) for z in range(1, 7)]
                  +[(x, 6, 10.5) for x in range(-2, 5)]+[(4, 5, 10.5), (4, 4, 10.5)])
        routes = [[spawn, junction, end], cycle]+([detour] if alternative else [])
        edges = {tuple(sorted((a, b))) for path in routes for a, b in zip(path, path[1:])}
        nodes = {point for edge in edges for point in edge}
        trace = detour+cycle[:9][::-1][1:]+[end] if alternative else [spawn]+cycle+[end]
        source = dict(facilities=[dict(id="spawn", xz=spawn[:2], datum_y=10,
                                      initial_reservation_width_depth_B=[4, 4])])
        def clear(ax, az, ay, bx, bz, by):
            return tuple(sorted(((ax, az, ay-1), (bx, bz, by-1)))) in edges
        return source, [dict(id="proved", points_x_z_y=trace)], dict(nodes=nodes, edges=edges), clear

    def test_reachability_rechecks_a_valid_simple_witness_after_history_pruning(self):
        source, walking, graph, clear = self._reach_cycle(True)
        with patch("generate_infrastructure._walking_collision",
                   return_value=(None, lambda x, z, y: (y, y), clear, None)):
            metrics, reachable = verify_reachability(source, walking, graph, {}, {}, None)
        self.assertIn("proved:end", metrics["proved_targets"])
        self.assertIn((0, -1, 11), reachable)

    def test_reachability_witness_cannot_gain_step_spacing_from_a_round_trip(self):
        source, walking, graph, clear = self._reach_cycle(False)
        with patch("generate_infrastructure._walking_collision",
                   return_value=(None, lambda x, z, y: (y, y), clear, None)):
            with self.assertRaisesRegex(ValueError, "F1から.*proved:end"):
                verify_reachability(source, walking, graph, {}, {}, None)

    def test_every_path_endpoint_needs_a_proved_connection_from_spawn(self):
        source = dict(facilities=[dict(id="spawn", xz=[0, 0], datum_y=10,
                                      initial_reservation_width_depth_B=[4, 4])])
        walking = [dict(id="main", points_x_z_y=[[0, 0, 10], [1, 0, 10]]),
                   dict(id="isolated", points_x_z_y=[[4, 0, 10]])]
        underground = dict(d4=dict(columns=[], palette=[]))
        graph = dict(nodes={(0, 0, 10), (1, 0, 10), (4, 0, 10)}, edges={((0, 0, 10), (1, 0, 10))})
        with self.assertRaisesRegex(ValueError, "F1から.*isolated"):
            verify_reachability(source, walking, graph, underground, {}, lambda x, z: (10, 0, 0))
        graph["nodes"].update(((2, 0, 10), (3, 0, 10)))
        metrics, reachable = verify_reachability(source, walking, graph, underground, {}, lambda x, z: (10, 0, 0))
        self.assertEqual(5, len(metrics["proved_targets"]))
        self.assertIn((4, 0, 10), reachable)

    def test_recovery_needs_a_side_contact_not_only_a_ceiling(self):
        def layout(y):
            return dict(deposits=[dict(id="residual", block="quartzite_hematite_ore", host="quartzite",
                                       ore_columns=[dict(x=2, z=0, ys=[y])])],
                        d4=dict(columns=[dict(x=2, z=0, runs=[y, y, 0])],
                                palette=[["ashen_frontier:quartzite_hematite_ore", "quartzite"]]))
        ground = lambda x, z: (10, 0, 0)
        ceiling = layout(13)
        ceiling["deposits"][0]["ore_columns"] = [dict(x=x, z=z, ys=[13]) for x in (0, 1) for z in (0, 1)]
        ceiling["d4"]["columns"] = [dict(x=x, z=z, runs=[13, 13, 0]) for x in (0, 1) for z in (0, 1)]
        with self.assertRaisesRegex(ValueError, "側面接触"):
            verify_recovery(ceiling, {(0, 0, 10)}, {}, ground)
        result = verify_recovery(layout(12), {(0, 0, 10)}, {}, ground)
        self.assertEqual(1, result[0]["residual_blocks"])
        self.assertEqual(1, result[0]["side_contacts"])
        self.assertEqual(1, verify_recovery(layout(13), {(0, 0, 10)}, {}, ground)[0]["side_contacts"])

    def test_recovery_excludes_ore_support_in_the_lower_half_step(self):
        columns = [dict(x=0, z=0, ys=[9]), dict(x=1, z=0, ys=[9]), dict(x=2, z=0, ys=[9, 10, 11])]
        underground = dict(deposits=[dict(id="residual", block="quartzite_hematite_ore", host="quartzite",
                                          ore_columns=columns)],
                           d4=dict(columns=[dict(x=row["x"], z=0, runs=[min(row["ys"]), max(row["ys"]), 0])
                                            for row in columns],
                                   palette=[["ashen_frontier:quartzite_hematite_ore", "quartzite"]]))
        cells = {(x, y, z): "minecraft:air" for x in (0, 1) for z in (0, 1) for y in range(10, 14)}
        for x, z in ((1, 0), (0, 1), (1, 1)):
            cells[x, 10, z] = "ashen_frontier:concrete_slab"
        with self.assertRaisesRegex(ValueError, "側面接触"):
            verify_recovery(underground, {(0, 0, 9.5)}, cells, lambda x, z: (20, 0, 0))
        cells[0, 10, 0] = "ashen_frontier:concrete_slab"
        self.assertEqual(5, verify_recovery(underground, {(0, 0, 9.5)}, cells,
                                          lambda x, z: (20, 0, 0))[0]["residual_blocks"])

    def test_all_four_oils_keep_seals_and_cannot_support_a_walkway(self):
        variants = [row["block"] for row in self.original["deposits"] if row["id"].startswith("oil_")]
        self.assertEqual(4, len(variants))
        doc = dict(deposits=[dict(block=block, ore_columns=[dict(x=i*100, z=0, ys=[-40])])
                             for i, block in enumerate(variants)])
        seals = oil_seals(doc)
        for i in range(4):
            self.assertIn((i*100+12, -40, 0), seals)
            self.assertNotIn((i*100+13, -40, 0), seals)
        empty = dict(doc, d4=dict(columns=[], palette=[]))
        self.assertEqual([], verify_recovery(empty, set(), {}, lambda x, z: (9, 0, 0)))
        pavement = {(x, z): 10 for x in (0, 1) for z in (0, 1)}
        for block in variants:
            cells = {(x, 10, z): "ashen_frontier:"+block for x in (0, 1) for z in (0, 1)}
            with self.assertRaisesRegex(ValueError, "最終の2B踏面"):
                verify_walkways(dict(walkways=[dict(id=block, kind="surface", points=[[0, 0, 10]])]),
                                empty, [], cells, lambda x, z: (9, 0, 0), pavement)

    def test_roof_is_measured_from_the_surface_after_road_excavation(self):
        item = dict(id="covered-passage", kind="underground", points=[[0, 0, 10]])
        underground = dict(d4=dict(columns=[], palette=[]))
        def check(surface):
            cells = {(x, 10, z): "ashen_frontier:concrete_floor" for x in (0, 1) for z in (0, 1)}
            for x in (0, 1):
                for z in (0, 1):
                    for y in (11, 12, 13):cells[x, y, z] = "minecraft:air"
                    cells[x, surface, z] = "ashen_frontier:concrete_floor"
                    for y in range(surface+1, 31):cells[x, y, z] = "minecraft:air"
            return verify_walkways(dict(walkways=[item]), underground, [], cells, lambda x, z: (30, 0, 0), {})
        with self.assertRaisesRegex(ValueError, "覆い"):
            check(24)
        self.assertEqual(12, check(25)[0]["minimum_roof_B"])


    def test_surface_walkway_cannot_fill_snow_cover(self):
        ground = lambda x, z: (10, 4, 1)
        for floor in (10.5, 11):
            with self.assertRaisesRegex(ValueError, "雪面"):
                put_walkway(dict(id="snow", kind="surface", points=[[0, 0, floor]]),
                            ground, set(), lambda *args: None)
        cells = {}
        put_walkway(dict(id="snow", kind="surface", points=[[0, 0, 10]]), ground, set(),
                    lambda x, y, z, block: merge_cell(cells, (x, y, z), block))
        self.assertEqual("ashen_frontier:concrete_floor", cells[0, 10, 0])

    def test_sight_uses_the_composed_space_not_short_axis_segments(self):
        underground = {"d4": {"columns": [], "palette": []}}
        def check(points):
            cells = {}
            for x, z, floor in points:
                for dx in (0, 1):
                    for dz in (0, 1):
                        cells[x+dx, floor, z+dz] = "ashen_frontier:concrete_floor"
                        for y in range(floor+1, floor+4):
                            cells[x+dx, y, z+dz] = "minecraft:air"
            return verify_sightlines({"walkways": []}, [{"id": "test", "points_x_z_y": points}],
                                     underground, cells, lambda x, z: (30, 0, 0), {})
        with self.assertRaisesRegex(ValueError, "24B"):
            check([[x, 0, 10] for x in range(40)])
        bent = [[x, 0, 10] for x in range(15)]+[[14, z, 10] for z in range(1, 15)]
        self.assertLessEqual(check(bent)[0]["maximum_artificial_sight_B"], 24)

    def test_sight_checks_the_origin_between_four_block_samples(self):
        ground = lambda x, z: (10, 0, 0)
        pavement = {(x, z): 10 for x in (0, 1) for z in range(6)}
        pavement.update({(x, z): 10 for x in range(35) for z in (2, 3)})
        cells = {(x, 10, z): "ashen_frontier:concrete_floor" for x, z in pavement}
        source = dict(walkways=[dict(id="junction", kind="surface")])
        walking = [dict(id="junction", points_x_z_y=[[0, z, 10] for z in range(5)])]
        with self.assertRaisesRegex(ValueError, "24B"):
            verify_sightlines(source, walking, {"d4": {"columns": [], "palette": []}},
                              cells, ground, pavement)

    def test_underground_sight_does_not_extend_over_a_lower_surface_lane(self):
        underground = dict(d4=dict(columns=[], palette=[]))
        cells = {}
        for x in range(40):
            floor = 10 if x < 12 else 0
            for z in (0, 1):
                cells[x, floor, z] = "ashen_frontier:concrete_floor"
                for y in range(floor+1, floor+4):
                    cells[x, y, z] = "minecraft:air"
        source = dict(walkways=[dict(id="upper", kind="underground")])
        walking = [dict(id="upper", points_x_z_y=[[0, 0, 10]])]
        ground = lambda x, z: (10 if x < 12 else 0, 0, 0)
        self.assertLessEqual(verify_sightlines(source, walking, underground, cells, ground, {})[0]
                             ["maximum_artificial_sight_B"], 24)
        for x in range(12, 40):
            for z in (0, 1):
                cells[x, 10, z] = "ashen_frontier:concrete_floor"
                for y in range(11, 14):
                    cells[x, y, z] = "minecraft:air"
        with self.assertRaisesRegex(ValueError, "24B"):
            verify_sightlines(source, walking, underground, cells, ground, {})

    def test_surface_sight_does_not_join_sky_above_another_floor(self):
        underground = {"d4": {"columns": [], "palette": []}}
        pavement = {(x, z): (10 if x < 14 else 0) for x in range(40) for z in (0, 1)}
        cells = {(x, floor, z): "ashen_frontier:concrete_floor" for (x, z), floor in pavement.items()}
        source = dict(walkways=[dict(id="upper", kind="surface"), dict(id="lower", kind="surface")])
        ground = lambda x, z: (10 if x < 14 else 0, 0, 0)
        upper = [dict(id="upper", points_x_z_y=[[0, 0, 10]])]
        maximum = verify_sightlines(source, upper, underground, cells, ground, pavement)[0]["maximum_artificial_sight_B"]
        self.assertLessEqual(maximum, 24)
        for (x, z), floor in pavement.items():
            for y in range(floor+1, floor+4):
                cells[x, y, z] = "minecraft:air"
        self.assertEqual(maximum, verify_sightlines(source, upper, underground, cells, ground, pavement)[0]["maximum_artificial_sight_B"])
        with self.assertRaisesRegex(ValueError, "24B"):
            verify_sightlines(source, [dict(id="lower", points_x_z_y=[[14, 0, 0]])],
                              underground, cells, ground, pavement)

    def test_surface_sight_still_rejects_flat_and_uniform_grade_roads(self):
        underground = {"d4": {"columns": [], "palette": []}}
        for slope in (False, True):
            points = [[x, 0, 10+(x//4)*.5 if slope else 10] for x in range(40)]
            item = dict(id="straight", kind="surface", points=points)
            ground = lambda x, z: (math.floor(10+(max(0, min(39, x))//4)*.5) if slope else 10, 0, 0)
            pavement = surface_sections([item])
            cells = {}
            put_walkway(dict(id="network", kind="surface", points=[]), ground, set(),
                        lambda x, y, z, block: merge_cell(cells, (x, y, z), block), sections=pavement)
            source = dict(walkways=[item])
            walking = verify_walkways(source, underground, [], cells, ground, pavement)
            with self.assertRaisesRegex(ValueError, "24B"):
                verify_sightlines(source, walking, underground, cells, ground, pavement)

    def test_sight_checks_other_standing_lanes_beside_the_selected_path(self):
        underground = {"d4": {"columns": [], "palette": []}}
        ground = lambda x, z: (10, 0, 0)
        pavement = {(x, z): 10 for x in range(4) for z in range(6)}
        pavement.update({(x, z): 10 for x in (2, 3) for z in range(40)})
        cells = {}
        put_walkway(dict(id="network", kind="surface", points=[]), ground, set(),
                    lambda x, y, z, block: merge_cell(cells, (x, y, z), block), sections=pavement)
        source = dict(walkways=[dict(id="junction", kind="surface",
                                    points=[[0, z, 10] for z in range(5)])])
        walking = verify_walkways(source, underground, [], cells, ground, pavement)
        selected = [dict(id=row["id"], points_x_z_y=row["points_x_z_y"]) for row in walking]
        self.assertLessEqual(verify_sightlines(source, selected, underground, cells, ground, pavement)[0]
                             ["maximum_artificial_sight_B"], 24)
        with self.assertRaisesRegex(ValueError, "24B"):
            verify_sightlines(source, walking, underground, cells, ground, pavement)

    def test_hollow_well_casing_does_not_hide_a_long_sightline(self):
        underground = {"d4": {"columns": [], "palette": []}}
        cells = {(x, y, z): "minecraft:air" for x in range(-1, 3)
                 for z in range(40) for y in (11, 12, 13)}
        walking = [{"id": "test", "points_x_z_y": [[0, 0, 10]]}]
        for x in range(-1, 3):
            for y in (11, 12, 13):
                cells[x, y, 12] = "ashen_frontier:concrete_floor"
        self.assertLessEqual(verify_sightlines({"walkways": []}, walking, underground, cells,
                                             lambda x, z: (30, 0, 0), {})[0]["maximum_artificial_sight_B"], 24)
        for x in range(-1, 3):
            cells[x, 12, 12] = "ashen_frontier:corroded_steel_pipe_casing"
        with self.assertRaisesRegex(ValueError, "24B"):
            verify_sightlines({"walkways": []}, walking, underground, cells, lambda x, z: (30, 0, 0), {})

    def test_fixed_recovery_floor_cannot_shift_by_half_a_block(self):
        underground = {"d4": {"columns": [], "palette": []}}
        cells = {}
        for x in (0, 1):
            for z in (0, 1):
                cells[x, 10, z] = "ashen_frontier:concrete_slab"
                for y in (11, 12, 13):cells[x, y, z] = "minecraft:air"
        item = dict(id="contact", kind="underground", points=[[0, 0, 10]], fixed_end=True)
        with self.assertRaisesRegex(ValueError, "踏面"):
            verify_walkways(dict(walkways=[item]), underground, [], cells, lambda x, z: (30, 0, 0), {})

    def test_retained_spur_uses_original_host_and_keeps_the_walkway_open(self):
        source = dict(rooms={"M01": [dict(id="room", center_x_z_floor_y=[4, 4, 10],
                         max_height_B=8, plan_polygon_xz=[[0, 0], [8, 0], [8, 8], [0, 8]])]},
                      walkways=[dict(kind="underground", points=[[1, 1, 10]])],
                      retained_spurs=[dict(room_id="room", columns_xz=[[1, 1], [5, 5], [6, 6]])])
        underground = {"d4": {"columns": [{"x": 5, "z": 5, "runs": [2, 18, 0]}],
                               "palette": [["ashen_frontier:basalt", "ashen_frontier:basalt"]]}}
        cells = {(1, 12, 1): "minecraft:air", (5, 12, 5): "minecraft:air", (6, 12, 6): "minecraft:air"}
        retain_native_spurs(source, underground, {(6, 12, 6): "minecraft:air"}, cells, lambda x, z: (40, 0, 0), {})
        self.assertEqual("minecraft:air", cells[1, 12, 1])
        self.assertNotIn((5, 12, 5), cells)
        self.assertEqual("minecraft:air", cells[6, 12, 6])
        cells[4, 12, 4] = "minecraft:air"
        source["retained_spurs"].append(dict(room_id="M02", columns_xz=[[1, 1], [4, 4]]))
        local_cuts = {"M02": {(1, 12, 1), (4, 12, 4)}}
        retain_native_spurs(source, underground, {}, cells, lambda x, z: (40, 0, 0), local_cuts)
        self.assertNotIn((4, 12, 4), cells)
        self.assertEqual("minecraft:air", cells[1, 12, 1])
        source["retained_spurs"][-1]["columns_xz"].append([5, 4])
        with self.assertRaisesRegex(ValueError, "局所跡の外"):
            retain_native_spurs(source, underground, {}, cells, lambda x, z: (40, 0, 0), local_cuts)

    def test_r3_rock_surface_uses_geology_and_preserves_pavement_bridges_facilities_and_tunnels(self):
        region = np.full((2048, 2048), 1, dtype=np.uint8)
        geology = np.full((2048, 2048), 10, dtype=np.uint8)
        # x in [0, 31], z in [0, 15] -> R3, geology 10 (granite); x in [-16, -1] -> R1
        ix0, iz0 = (0 + 16384) // 16, (0 + 16384) // 16
        region[iz0, ix0:ix0 + 2] = 3
        geology[iz0, ix0] = 10
        geology[iz0, ix0 + 1] = 8
        profiles = {
            "thickness_salt": "geology_thickness",
            "profiles": {
                "10": {
                    "reference_y": 200,
                    "dip": {"anchor_xz": [0, 0], "gradient_xz": [0, 0]},
                    "basement": "minecraft:granite",
                    "layers_top_to_bottom": [{"id": "G05_0", "rock": "minecraft:granite", "thickness_blocks": [32, 32]}],
                },
                "8": {
                    "reference_y": 200,
                    "dip": {"anchor_xz": [0, 0], "gradient_xz": [0, 0]},
                    "basement": "ashen_frontier:gneiss",
                    "layers_top_to_bottom": [{"id": "G03_0", "rock": "ashen_frontier:gneiss", "thickness_blocks": [24, 24]}],
                },
            },
        }
        # Preserve facility box at x in [4, 7], z in [0, 3]
        policy = RockSurfacePolicy(region, geology, profiles, 520026, target_regions=(3,),
                                   preserved_boxes=((4, 0, 7, 3),))
        cells = {}
        put = lambda x, y, z, block: merge_cell(cells, (x, y, z), block)
        # Surface walkway crossing R1(-4.. -1), R3 granite(0..3), F3 facility(4..7), R3 bridge(8..9), R3 gneiss(16..18)
        item = dict(id="boundary-test", kind="surface",
                    points=[[-10, 0, 100.0], [0, 0, 100.0], [2, 0, 100.5], [5, 0, 100.0],
                            [6, 0, 100.5], [7, 0, 101.0], [8, 0, 101.5], [9, 0, 102.0],
                            [10, 0, 101.5], [11, 0, 101.0], [12, 0, 100.5], [16, 0, 100.0], [18, 0, 100.5]])
        def ground(x, z):
            if 8 <= x <= 10:
                return (99, 2, 1)  # water bridge
            return (99, 0, 0)
        put_walkway(item, ground, set(), put,
                    sections={(-10, 0): 100.0, (0, 0): 100.0, (2, 0): 100.5, (5, 0): 100.0,
                              (9, 0): 102.0, (16, 0): 100.0, (18, 0): 100.5})
        cells = apply_rock_surface(cells, dict(walkways=[item], underground=[]), {}, ground, policy)
        # R1 preserved as concrete
        self.assertEqual("ashen_frontier:concrete_floor", cells[-10, 100, 0])
        # R3 granite full block & granite_slab
        self.assertEqual("minecraft:granite", cells[0, 100, 0])
        self.assertEqual("minecraft:granite", cells[2, 100, 0])
        self.assertEqual("minecraft:granite_slab", cells[2, 101, 0])
        # Preserved facility interior in R3 stays concrete
        self.assertEqual("ashen_frontier:concrete_floor", cells[5, 100, 0])
        # Preserved bridge in R3 stays concrete/steel
        self.assertEqual("ashen_frontier:concrete_floor", cells[9, 102, 0])
        self.assertEqual("ashen_frontier:corroded_steel_floor", cells[9, 101, 0])
        # R3 gneiss full block & andesite_slab
        self.assertEqual("ashen_frontier:gneiss", cells[16, 100, 0])
        self.assertEqual("minecraft:andesite_slab", cells[18, 101, 0])

        # Underground walkway: open approach in R3 becomes rock, covered tunnel stays concrete
        ug_cells = {}
        ug_put = lambda x, y, z, block: merge_cell(ug_cells, (x, y, z), block)
        ug_item = dict(id="portal-test", kind="underground", portal_transition_B=20,
                       points=[[0, 0, 100.0], [16, 0, 100.0]])
        ug_ground = lambda x, z: (101 if x < 8 else 120, 0, 0)
        put_walkway(ug_item, ug_ground, set(), ug_put, sections={(0, 0): 100.0, (16, 0): 100.0})
        ug_cells = apply_rock_surface(ug_cells, dict(walkways=[ug_item], underground=[]), {}, ug_ground, policy)
        self.assertEqual("minecraft:granite", ug_cells[0, 100, 0])
        self.assertEqual("ashen_frontier:concrete_floor", ug_cells[16, 100, 0])

    def test_earth_003_mining_rock_surface_input_matches_contract_and_boundaries(self):
        config_path = ROOT / "tools/fixed-map/input/earth_003/mining_rock_surface.json"
        asset_dir = ROOT / MAP_RESOURCES / "earth_002"
        config = json.loads(config_path.read_text(encoding="utf-8"))
        policy = RockSurfacePolicy.from_config(config_path, asset_dir, self.original, verify_hashes=True)
        self.assertEqual("earth_003", config["map_version"])
        self.assertEqual([3], config["target_regions"])
        self.assertEqual(0, config["metrics"]["d5_column_delta"])
        self.assertEqual(0, config["metrics"]["features_delta"])
        self.assertFalse(config["metrics"]["extra_global_search"])
        self.assertEqual(0, config["metrics"]["non_r3_changed_cells"])
        self.assertEqual(0, config["metrics"]["facility_changed_cells"])
        self.assertGreater(len(config["target_segments"]), 0)
        self.assertGreater(len(config["preserved_segments"]["surface_pavement_outside_r3"]), 0)
        self.assertGreater(len(config["preserved_segments"]["underground_axes"]), 0)
        self.assertEqual(set(ALLOWED_ROCK_SLABS.values()), set(config["rock_to_slab"].values()))
        categories = {row["category"] for row in config["boundary_samples"]}
        self.assertTrue({"region_boundary", "facility_boundary", "portal_boundary",
                         "rock_slab_step", "preserved_bridge"}.issubset(categories))
        for sample in config["boundary_samples"]:
            x, y, z = sample["xyz"]
            self.assertNotEqual("minecraft:air", sample["earth_002_block"])
            self.assertNotEqual("minecraft:air", sample["earth_003_block"])
            self.assertEqual(sample["region"], policy.region_at(x, z))
            self.assertEqual(sample["native_rock"], policy.rock_at(x, y, z))
            self.assertEqual(sample["in_preserved_facility"], policy.in_preserved_structure(x, z))
            if sample["category"] == "preserved_bridge":
                self.assertEqual(sample["earth_002_block"], sample["earth_003_block"])


if __name__ == "__main__":
    unittest.main()
