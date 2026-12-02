package io.github.rs0325.ashenfrontier.world;

import io.github.rs0325.ashenfrontier.core.SoilContamination;
import io.github.rs0325.ashenfrontier.core.SoilContamination.Kind;
import java.util.ArrayList;
import java.util.List;

/** 新版の自然表層。土の質と6汚染を分離し、変化のない位置は保存しない。 */
final class FixedSoil {
    private record Source(Kind kind,int x,int z,int[] distances) {}
    private static final SoilContamination NATURAL=new SoilContamination(1e-5,0,.05,6.5,20,0);
    private static final SoilContamination INDUSTRIAL=new SoilContamination(5e-5,1e-6,.05,6.5,20,0);
    private final FixedMapData map;
    private final FixedUnderground underground;
    private final List<Source> sources;
    private final int[][] reserve;
    private final List<int[]> portals;

    FixedSoil(MapVersion version,FixedMapData map,FixedUnderground underground) {
        this.map=map;this.underground=underground;
        var doc=FixedWaterSources.catalogue(version).layout.document;
        reserve=WaterLayout.points(doc.getAsJsonObject("beds").getAsJsonArray("reserve_outline"));
        var sources=new ArrayList<Source>();
        for(var v:doc.getAsJsonArray("pollution_sources")) {
            var a=v.getAsJsonObject();var xz=a.getAsJsonArray("xz");
            for(var entry:a.getAsJsonObject("radii").entrySet()) {
                Kind kind=switch(entry.getKey()) {
                    case "M"->Kind.METALS;case "O"->Kind.ORGANICS;case "S"->Kind.SALTS;
                    case "A"->Kind.ACIDITY;case "R"->Kind.RADIOACTIVE;case "B"->Kind.BIOLOGICAL;
                    default->throw new IllegalArgumentException("未知の汚染種");
                };
                int[] radius=new int[4];for(int i=0;i<4;i++)radius[i]=entry.getValue().getAsJsonArray().get(i).getAsInt();
                sources.add(new Source(kind,xz.get(0).getAsInt(),xz.get(1).getAsInt(),radius));
            }
        }
        this.sources=List.copyOf(sources);
        var portals=new ArrayList<int[]>();
        for(var v:doc.getAsJsonArray("protected_portals")) {
            var row=v.getAsJsonArray();portals.add(new int[]{row.get(0).getAsInt(),row.get(1).getAsInt(),row.get(2).getAsInt()});
        }
        this.portals=List.copyOf(portals);
    }

    static int quality(FixedMapData map,int x,int z) {
        int region=map.region(x,z),unit=map.landformId(x,z);
        if(region<1 || region>7 || unit==1 || unit==2 || unit==37 || unit==39 || unit==40 || unit==32)return 0;
        return switch(region) {case 1,2->unit==3?2:1;case 3,7->2;default->3;};
    }
    static int surfaceQuality(FixedMapData map,int x,int z,double patch) {
        double shift=(patch-.5)*24,px=x+shift-16,pz=z-shift*.75-16;
        int x0=(int)Math.floor(px/32)*32,z0=(int)Math.floor(pz/32)*32;
        double tx=(px-x0)/32,tz=(pz-z0)/32;
        int a=quality(map,x0+16,z0+16),b=quality(map,x0+48,z0+16);
        int c=quality(map,x0+16,z0+48),d=quality(map,x0+48,z0+48);
        double value=TerrainMath.bilinear(a,b,c,d,TerrainMath.smooth(tx),TerrainMath.smooth(tz));
        // 鞍部が分類閾値に一致し、1Bの接触になることを避ける。
        return (int)Math.floor(value+.5625);
    }

    static boolean initialBed(int x,int y,int z) {return x>=-6680&&x< -6676&&z>=-8198&&z< -8194&&y==83;}

    private SoilContamination reserve(int x,int z) {
        double background=TerrainMath.noise(map.seed(),"reserve_background",x,z,48);
        double organic=TerrainMath.smooth((TerrainMath.noise(map.seed(),"reserve_pesticides",x,z,24)-.65)/.15);
        double salt=TerrainMath.smooth((TerrainMath.noise(map.seed(),"reserve_irrigation",x,z,32)-.65)/.15);
        double bio=TerrainMath.smooth((TerrainMath.noise(map.seed(),"reserve_drainage",x,z,20)-.65)/.15);
        return new SoilContamination((12+14*background)*1e-6,(.04+.12*background+1.25*organic)*1e-6,
                .07+.05*background+.15*salt,6.1+.6*background,15+20*background,1e4+7e4*background+1.4e6*bio);
    }
    SoilContamination surface(int x,int z,double coast,int ground) {
        int region=map.region(x,z);
        if(region<1 || region>7 || coast<0)return SoilContamination.CLEAN;
        if(WaterLayout.inside(reserve,x,z))return reserve(x,z);
        double east=x+7000,north=-(z+6200),along=(east+north)/Math.sqrt(2);
        boolean affected=coast<=192 || along>=0&&along<1200
                && Math.abs((east-north)/Math.sqrt(2))<96*(1-along/1200)+12;
        if(!affected)for(var source:sources) {
            int reach=source.distances[3]+64;
            if(Math.abs(x-source.x)<=reach && Math.abs(z-source.z)<=reach) {affected=true;break;}
        }
        if(!affected)return region==5||region==6?INDUSTRIAL:NATURAL;
        double[] values={region==5||region==6?5e-5:1e-5,region==5||region==6?1e-6:0,.05,6.5,20,0};
        for(var s:sources) {
            int outer=s.distances[3];
            if(Math.abs(x-s.x)>outer+64 || Math.abs(z-s.z)>outer+64)continue;
            double warpX=(TerrainMath.noise(map.seed(),"soil_x_"+s.kind,x,z,173)-.5)*40;
            double warpZ=(TerrainMath.noise(map.seed(),"soil_z_"+s.kind,x,z,137)-.5)*40;
            double distance=Math.hypot(x-s.x+warpX,z-s.z+warpZ);
            if(distance>outer+64)continue;
            double base=s.kind==Kind.ACIDITY?activity(6.5):SoilContamination.CLEAN.value(s.kind);
            double previous=s.kind==Kind.ACIDITY?activity(2.9):s.kind.boundary(4)*2;
            int from=0;double value=base;
            for(int i=0;i<4;i++) {
                double edge=s.kind==Kind.ACIDITY?activity(s.kind.boundary(4-i)):s.kind.boundary(4-i);
                if(distance<=s.distances[i]) {value=previous+(edge-previous)*(distance-from)/(s.distances[i]-from);break;}
                previous=edge;from=s.distances[i];
            }
            if(distance>outer)value=previous+(base-previous)*(distance-outer)/64;
            merge(values,s.kind,s.kind==Kind.ACIDITY?-Math.log10(value):value);
        }
        if(coast<=192)merge(values,Kind.SALTS,coast<=64?Math.min(Math.nextDown(.8),.4+.4*(1-coast/64)):
                Math.min(Math.nextDown(.4),.2+.2*(192-coast)/128));
        if(along>=0&&along<1200) {
            double width=96*(1-along/1200);
            double across=Math.abs((east-north)/Math.sqrt(2)+(TerrainMath.noise(map.seed(),"soil_plume",x,z,97)-.5)*24);
            if(across<width)merge(values,Kind.RADIOACTIVE,100+299*(1-along/1200)*(1-across/width));
        }
        var result=new SoilContamination(values[0],values[1],values[2],values[3],values[4],values[5]);
        boolean protect=false;
        if(result.severe()) {
            protect=underground.surfaceWalkNear(x,z,ground,4);
            if(!protect)for(var p:portals)if(Math.abs(ground-p[2])<=4 && Math.abs(x-p[0])<=12 && Math.abs(z-p[1])<=12){protect=true;break;}
        }
        if(!protect)return result;
        return new SoilContamination(Math.min(values[0],Math.nextDown(Kind.METALS.boundary(3))),
                Math.min(values[1],Math.nextDown(Kind.ORGANICS.boundary(3))),
                Math.min(values[2],Math.nextDown(Kind.SALTS.boundary(3))),
                Math.max(values[3],Kind.ACIDITY.boundary(3)),Math.min(values[4],Math.nextDown(Kind.RADIOACTIVE.boundary(3))),
                Math.min(values[5],Math.nextDown(Kind.BIOLOGICAL.boundary(3))));
    }
    private static double activity(double ph){return Math.pow(10,-ph);}
    private static void merge(double[] values,Kind kind,double value) {
        int i=kind.ordinal();values[i]=kind==Kind.ACIDITY?Math.min(values[i],value):Math.max(values[i],value);
    }
}
