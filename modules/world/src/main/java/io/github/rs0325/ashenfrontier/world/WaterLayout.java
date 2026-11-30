package io.github.rs0325.ashenfrontier.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

/** 承認した静的な透水域。地下空間や水面を生成するものではない。 */
final class WaterLayout {
    record Aquifer(String id, int index, int low, int head, int high, int yieldPercent,
                   int quality, int[][] outline, int[] profiles, int x0, int z0, int width, int depth) {
        boolean contains(int x, int z) {
            if (x < x0 || z < z0 || x >= x0 + width || z >= z0 + depth) return false;
            return inside(outline,x,z) && inside(outline,x+1,z) && inside(outline,x,z+1) && inside(outline,x+1,z+1);
        }
        boolean profile(int id) {
            for (int p : profiles) if (p == id) return true;
            return false;
        }
        boolean permeable(BlockState state) {
            String name = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
            if (index == 0) return name.equals("gneiss");
            if (index == 1 || index == 6) return name.equals("limestone") || name.equals("sandstone")
                    || name.equals("gravel") || name.equals("river_gravel");
            return switch (name) {
                case "gneiss", "quartzite", "slate", "stone", "granite", "diorite", "andesite",
                        "basalt", "tuff", "limestone", "sandstone", "peridotite" -> true;
                default -> false;
            };
        }
        boolean eligible(FixedTerrain terrain, int x, int z) {
            var map = terrain.map();
            if (!contains(x,z) || !profile(map.geologyProfile(x,z)) || map.coastDistance(x,z) < 0
                    || map.waterInventoryId(x,z) != 0) return false;
            var column = terrain.column(x,z);
            int consecutive = 0;
            for (int y = low; y <= head; y++) {
                if (column.waterProtected(y) || !permeable(column.state(y))
                        || !column.state(y).equals(column.rockState(y))) consecutive = 0;
                else if (++consecutive >= 4) return true;
            }
            return false;
        }
        long mass(long area, boolean capacity) {
            return Math.multiplyExact(Math.multiplyExact(area, yieldPercent),
                    Math.multiplyExact((capacity ? high : head) - low, 10_000_000L));
        }
    }

    final List<Aquifer> aquifers;
    final JsonObject document;

    WaterLayout(JsonObject doc) {
        document = doc;
        var values = new ArrayList<Aquifer>();
        for (var v : doc.getAsJsonArray("aquifers")) {
            var a = v.getAsJsonObject();
            int[][] poly = points(a.getAsJsonArray("envelope_xz"));
            int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
            for (int[] p : poly) { minX=Math.min(minX,p[0]);minZ=Math.min(minZ,p[1]);maxX=Math.max(maxX,p[0]);maxZ=Math.max(maxZ,p[1]); }
            var ps = a.getAsJsonArray("allowed_geology");
            int[] profiles = new int[ps.size()];
            for (int i=0;i<ps.size();i++) profiles[i]=Integer.parseInt(ps.get(i).getAsString().substring(1))+5;
            int low=a.get("minimum_head_y").getAsInt(), head=a.get("initial_head_y").getAsInt(), high=a.get("maximum_head_y").getAsInt();
            int sy=a.get("specific_yield").getAsBigDecimal().movePointRight(2).intValueExact();
            if (!(low < head && head <= high && sy > 0 && sy <= 100)) throw new IllegalArgumentException("帯水層の水頭/比産出率");
            values.add(new Aquifer(a.get("id").getAsString(), values.size(), low,head,high,sy,
                    a.get("quality_id").getAsInt(),poly,profiles,minX,minZ,maxX-minX+1,maxZ-minZ+1));
        }
        if (values.size()!=7) throw new IllegalArgumentException("承認した帯水層は7系です");
        aquifers=List.copyOf(values);
    }

    static int[][] points(JsonArray array) {
        int[][] result=new int[array.size()][2];
        for(int i=0;i<result.length;i++)for(int j=0;j<2;j++)result[i][j]=array.get(i).getAsJsonArray().get(j).getAsInt();
        return result;
    }
    static boolean inside(int[][] polygon,double x,double z) {
        boolean inside=false;
        for(int i=0,j=polygon.length-1;i<polygon.length;j=i++) {
            var a=polygon[i];var b=polygon[j];
            if((a[1]>z)!=(b[1]>z) && x<(double)(b[0]-a[0])*(z-a[1])/(b[1]-a[1])+a[0])inside=!inside;
        }
        return inside;
    }
}
