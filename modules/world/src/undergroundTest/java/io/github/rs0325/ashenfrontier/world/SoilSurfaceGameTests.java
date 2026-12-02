package io.github.rs0325.ashenfrontier.world;

import io.github.rs0325.ashenfrontier.core.catalog.NatureContent;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("ashen_frontier_soil_surface")
@PrefixGameTestTemplate(false)
public final class SoilSurfaceGameTests {
    @GameTest(template="empty",templateNamespace="ashen_frontier_soil_surface",timeoutTicks=12000)
    public static void allSoilTransitionColumnsHaveNoOneBlockNoise(GameTestHelper h) throws Exception {
        var generator=TerrainBasisGameTests.generator(h);var terrain=generator.terrain();
        var map=FixedMapData.require(generator.mapVersion());
        int size=(MapCoordinates.MAX-MapCoordinates.MIN)/16,stride=size+9;
        byte[] controls=new byte[stride*stride];
        for(int z=0;z<stride;z++)for(int x=0;x<stride;x++) {
            int px=MapCoordinates.MIN+(x-4)*16,pz=MapCoordinates.MIN+(z-4)*16;
            if(MapCoordinates.contains(px,pz))
                controls[z*stride+x]=(byte)(FixedSoil.quality(map,px,pz)|(map.landformId(px,pz)!=0?8:0));
        }
        var poor=NatureContent.block("poor_soil");
        var degraded=NatureContent.block("degraded_soil");
        var fertile=NatureContent.block("fertile_soil");
        h.assertTrue(checker(1,2,2,1)&&isolated(2,1,1,1,1),"検査用の市松/孤立点を拒否しません");
        for(boolean actual:new boolean[]{false,true}) {
            long checked=0,sampled=0,stencils=0,checkers=0,dots=0;String example="";
            int[][] values=new int[18][18],columns=new int[18][18];
            var soils=new net.minecraft.world.level.block.Block[]{poor,degraded,fertile};
            for(int iz=4;iz<size+4;iz++)for(int ix=4;ix<size+4;ix++) {
                if(((controls[iz*stride+ix]|controls[iz*stride+ix+1]
                        |controls[(iz+1)*stride+ix]|controls[(iz+1)*stride+ix+1])&8)==0)continue;
                int low=3,high=0;
                for(int dz=-4;dz<=4;dz++)for(int dx=-4;dx<=4;dx++) {
                    int value=controls[(iz+dz)*stride+ix+dx]&7;
                    low=Math.min(low,value);high=Math.max(high,value);
                }
                if(low==high)continue;
                int x0=MapCoordinates.MIN+(ix-4)*16,z0=MapCoordinates.MIN+(iz-4)*16;
                for(int z=0;z<18;z++)for(int x=0;x<18;x++) {
                    int px=x0+x-1,pz=z0+z-1;
                    values[z][x]=FixedSoil.surfaceQuality(map,px,pz,
                            TerrainMath.noise(map.seed(),"d3_surface",px,pz,48));
                    columns[z][x]=-1;
                }
                for(int z=1;z<=16;z++)for(int x=1;x<=16;x++) {
                    int a=values[z][x],b=values[z][x+1],c=values[z+1][x],d=values[z+1][x+1];
                    int left=values[z][x-1],north=values[z-1][x];
                    checked++;
                    // 異なる土質の市松・孤立点は境界に限る。均質部も1Bの材質場は走査する。
                    if(actual) {
                        if(a==b&&a==c&&a==d&&a==left&&a==north)continue;
                        stencils++;
                        a=soilColumn(terrain,columns,soils,x0,z0,x,z);
                        b=soilColumn(terrain,columns,soils,x0,z0,x+1,z);
                        c=soilColumn(terrain,columns,soils,x0,z0,x,z+1);
                        d=soilColumn(terrain,columns,soils,x0,z0,x+1,z+1);
                        left=soilColumn(terrain,columns,soils,x0,z0,x-1,z);
                        north=soilColumn(terrain,columns,soils,x0,z0,x,z-1);
                    }
                    if(checker(a,b,c,d)) {checkers++;example=(x0+x-1)+","+(z0+z-1);}
                    if(isolated(a,left,b,north,c)&&(!actual||left>0&&b>0&&north>0&&c>0)) {
                        dots++;example=(x0+x-1)+","+(z0+z-1);
                    }
                }
                if(actual)for(var row:columns)for(int value:row)if(value>=0)sampled++;
            }
            com.mojang.logging.LogUtils.getLogger().info("SOIL_TRANSITIONS actual={} envelope_columns={} sampled_columns={} boundary_stencils={} checkerboards={} isolated={} example={}",
                    actual,checked,sampled,stencils,checkers,dots,example);
            h.assertTrue(checked>100000&&(!actual||sampled>10000),"移行帯全体を1B間隔で調べていません");
            h.assertTrue(checkers==0&&dots==0,"1Bの市松/孤立点: actual="+actual+" "+checkers+"/"+dots+" "+example);
        }
        int[][] anchors={{-6255,-8293,146},{-6354,-7812,102},{-6662,-7696,109}};
        for(var p:anchors) {
            int[][] cells=new int[18][18];for(var row:cells)java.util.Arrays.fill(row,-1);
            var soils=new net.minecraft.world.level.block.Block[]{poor,degraded,fertile};
            int a=soilColumn(terrain,cells,soils,p[0],p[1],1,1),b=soilColumn(terrain,cells,soils,p[0],p[1],2,1);
            int c=soilColumn(terrain,cells,soils,p[0],p[1],1,2),d=soilColumn(terrain,cells,soils,p[0],p[1],2,2);
            h.assertTrue(!checker(a,b,c,d),"レビュー位置の実列に市松が残っています");
            for(int z=0;z<2;z++)for(int x=0;x<2;x++)
                h.assertTrue(terrain.column(p[0]+x,p[1]+z).surfaceY()==p[2],"反例位置の地表高を変えました");
        }
        h.succeed();
    }

    private static int soilColumn(FixedTerrain terrain,int[][] cells,net.minecraft.world.level.block.Block[] soils,
                                  int x0,int z0,int x,int z) {
        if(cells[z][x]>=0)return cells[z][x];
        var column=terrain.column(x0+x-1,z0+z-1);
        var state=column.state(column.topY());int value=0;
        for(int i=0;i<soils.length;i++)if(state.is(soils[i]))value=i+1;
        return cells[z][x]=value;
    }

    private static boolean checker(int a,int b,int c,int d) {
        return a>0&&b>0&&a==d&&b==c&&a!=b;
    }

    private static boolean isolated(int a,int left,int right,int north,int south) {
        return a>0&&a!=left&&a!=right&&a!=north&&a!=south;
    }
}
