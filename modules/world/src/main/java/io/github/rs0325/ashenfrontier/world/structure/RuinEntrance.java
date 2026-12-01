package io.github.rs0325.ashenfrontier.world.structure;

import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** 一般棟の指定入口から直外へ出入りする1B段差を、半段を含む実衝突形状で検査する。 */
public final class RuinEntrance {
    private RuinEntrance() {}

    /** localは原稿の入口下側AIRセル（+Xに幅2、外側は-Z）。回転後の支持/頭上2Bと支持面差1B以下を両列で検査する。 */
    public static boolean accessible(FacilityManifest building,BlockPos local,Function<BlockPos,BlockState> blocks) {
        for(int dx=0;dx<2;dx++) {
            var inside=building.transform(local.offset(dx,0,0));var outside=building.transform(local.offset(dx,0,-1));
            double floor=surface(inside,inside.getY()-1,inside.getY(),blocks);
            double approach=Double.isFinite(floor)?surface(outside,floor-1,floor+1,blocks):Double.NaN;
            if(!Double.isFinite(floor)||!Double.isFinite(approach)||Math.abs(floor-approach)>1)return false;
        }
        return true;
    }

    private static double surface(BlockPos foot,double minHeight,double maxHeight,Function<BlockPos,BlockState> blocks) {
        for(int y=(int)Math.ceil(maxHeight)-1;y>=(int)Math.floor(minHeight)-1;y--) {
            var p=new BlockPos(foot.getX(),y,foot.getZ());var state=blocks.apply(p);
            if(!state.getFluidState().isEmpty())return Double.NaN;
            var shape=state.getCollisionShape(EmptyBlockGetter.INSTANCE,p);
            if(shape.isEmpty())continue;
            double height=y+shape.max(Direction.Axis.Y);
            if(height<minHeight||height>maxHeight)continue;
            for(int yy=(int)Math.floor(height);yy<Math.ceil(height+2);yy++) {
                var head=new BlockPos(p.getX(),yy,p.getZ());var headState=blocks.apply(head);
                if(!headState.getFluidState().isEmpty())return Double.NaN;
                for(var box:headState.getCollisionShape(EmptyBlockGetter.INSTANCE,head).toAabbs())
                    if(yy+box.minY<height+2&&yy+box.maxY>height)return Double.NaN;
            }
            return height;
        }
        return Double.NaN;
    }
}
