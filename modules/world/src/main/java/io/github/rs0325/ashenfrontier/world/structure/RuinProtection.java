package io.github.rs0325.ashenfrontier.world.structure;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.AABB;

/** 一般棟の制作・検査で共有する、確定保護入力の施工禁止体積。 */
public final class RuinProtection {
    private RuinProtection() {}

    /** 予約・実列・個別配置・支持/頭上・採取rayを水平余裕付きで読む。予備地は全高度を保留する。 */
    public static List<AABB> read(JsonObject input) {
        var boxes=new ArrayList<AABB>();
        for(var value:input.getAsJsonArray("objects")) {
            var o=value.getAsJsonObject();double margin=o.has("horizontal_margin_B")?o.get("horizontal_margin_B").getAsDouble():32;
            if(o.has("reservation_xz")) {
                var b=o.getAsJsonArray("reservation_xz");
                // 制作側が従来使ってきた、予約上端側にも1B残す保守的な検索範囲を保つ。
                boxes.add(new AABB(b.get(0).getAsDouble()-margin,-128,b.get(1).getAsDouble()-margin,b.get(2).getAsDouble()+margin+1,576,b.get(3).getAsDouble()+margin+1));
            }
            if(o.has("bounds")) {
                var b=o.getAsJsonArray("bounds");
                boxes.add(new AABB(b.get(0).getAsDouble()-margin,b.get(1).getAsDouble(),b.get(2).getAsDouble()-margin,b.get(3).getAsDouble()+margin+1,b.get(4).getAsDouble()+1,b.get(5).getAsDouble()+margin+1));
            }
            if(o.has("columns"))for(var column:o.getAsJsonArray("columns")) {
                var b=column.getAsJsonArray();
                boxes.add(new AABB(b.get(0).getAsDouble()-margin,b.get(2).getAsDouble(),b.get(1).getAsDouble()-margin,b.get(0).getAsDouble()+margin+1,b.get(3).getAsDouble()+1,b.get(1).getAsDouble()+margin+1));
            }
            if(o.has("outline_xz")) {
                double x0=Double.POSITIVE_INFINITY,z0=x0,x1=Double.NEGATIVE_INFINITY,z1=x1;
                for(var point:o.getAsJsonArray("outline_xz")) {
                    var b=point.getAsJsonArray();double x=b.get(0).getAsDouble(),z=b.get(1).getAsDouble();
                    x0=Math.min(x0,x);z0=Math.min(z0,z);x1=Math.max(x1,x);z1=Math.max(z1,z);
                }
                boxes.add(new AABB(x0-margin,-128,z0-margin,x1+margin+1,576,z1+margin+1));
            }
            if(o.has("placements"))for(var p:o.getAsJsonArray("placements"))point(boxes,p.getAsJsonObject(),"xyz",margin);
            if(o.has("positions"))for(var p:o.getAsJsonArray("positions"))point(boxes,p.getAsJsonArray(),margin);
            for(String field:List.of("portal_x_y_z","intake_xyz","standing_xyz"))point(boxes,o,field,margin);
            if(o.has("access_x_z_support_y"))for(var p:o.getAsJsonArray("access_x_z_support_y"))support(boxes,p.getAsJsonArray(),margin);
            if(o.has("initial_stock")) {
                var stock=o.getAsJsonObject("initial_stock");
                point(boxes,stock,"proposed_handoff_x_y_z",margin);point(boxes,stock,"existing_connection_x_y_z",margin);
            }
            if(o.has("parts"))for(var p:o.getAsJsonArray("parts"))point(boxes,p.getAsJsonObject(),"origin",margin);
        }
        for(String access:List.of("gathering_access","resource_access"))for(var value:input.getAsJsonArray(access)) {
            var o=value.getAsJsonObject();point(boxes,o,"xyz",32);support(boxes,o.getAsJsonArray("standing_x_z_support_y"),32);
            var eye=o.getAsJsonArray("eye_xyz");var aim=o.getAsJsonArray("aim_xyz");
            boxes.add(new AABB(Math.min(eye.get(0).getAsDouble(),aim.get(0).getAsDouble())-32,
                    Math.min(eye.get(1).getAsDouble(),aim.get(1).getAsDouble()),Math.min(eye.get(2).getAsDouble(),aim.get(2).getAsDouble())-32,
                    Math.max(eye.get(0).getAsDouble(),aim.get(0).getAsDouble())+33,
                    Math.max(eye.get(1).getAsDouble(),aim.get(1).getAsDouble())+1,Math.max(eye.get(2).getAsDouble(),aim.get(2).getAsDouble())+33));
        }
        return List.copyOf(boxes);
    }

    private static void point(List<AABB> boxes,JsonObject o,String field,double margin) {
        if(o.has(field))point(boxes,o.getAsJsonArray(field),margin);
    }
    private static void point(List<AABB> boxes,com.google.gson.JsonArray b,double margin) {
        double x=b.get(0).getAsDouble(),y=b.get(1).getAsDouble(),z=b.get(2).getAsDouble();
        boxes.add(new AABB(x-margin,y,z-margin,x+margin+1,y+1,z+margin+1));
    }
    private static void support(List<AABB> boxes,com.google.gson.JsonArray b,double margin) {
        double x=b.get(0).getAsDouble(),z=b.get(1).getAsDouble(),y=b.get(2).getAsDouble();
        boxes.add(new AABB(x-margin,Math.floor(y),z-margin,x+margin+1,y+3,z+margin+1));
    }

    /** 1B施工セルの外接箱が、読み取った保護体積を一つでも侵すかを返す。 */
    public static boolean intersects(BoundingBox bounds,List<AABB> boxes) {
        var actual=new AABB(bounds.minX(),bounds.minY(),bounds.minZ(),bounds.maxX()+1,bounds.maxY()+1,bounds.maxZ()+1);
        return boxes.stream().anyMatch(actual::intersects);
    }
}
