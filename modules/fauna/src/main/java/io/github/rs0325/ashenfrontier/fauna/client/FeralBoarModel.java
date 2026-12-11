package io.github.rs0325.ashenfrontier.fauna.client;

import io.github.rs0325.ashenfrontier.core.AshenFrontierCore;
import io.github.rs0325.ashenfrontier.fauna.FeralBoarEntity;
import net.minecraft.client.model.HierarchicalModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.util.Mth;

/** 凶暴化した野生化ブタの四足モデル（64x64 UV）。 */
public final class FeralBoarModel extends HierarchicalModel<FeralBoarEntity> {
    public static final ModelLayerLocation LAYER_LOCATION =
            new ModelLayerLocation(AshenFrontierCore.id("feral_boar"), "main");

    private final ModelPart root;
    private final ModelPart head;
    private final ModelPart frontLeftLeg;
    private final ModelPart frontRightLeg;
    private final ModelPart backLeftLeg;
    private final ModelPart backRightLeg;
    private final ModelPart tail;

    public FeralBoarModel(ModelPart root) {
        this.root = root;
        this.head = root.getChild("head");
        this.frontLeftLeg = root.getChild("front_left_leg");
        this.frontRightLeg = root.getChild("front_right_leg");
        this.backLeftLeg = root.getChild("back_left_leg");
        this.backRightLeg = root.getChild("back_right_leg");
        this.tail = root.getChild("tail");
    }

    public static LayerDefinition createBodyLayer() {
        MeshDefinition mesh = new MeshDefinition();
        PartDefinition root = mesh.getRoot();

        PartDefinition head = root.addOrReplaceChild("head",
                CubeListBuilder.create().texOffs(0, 0).addBox(-4.0F, -4.0F, -6.0F, 8.0F, 7.0F, 6.0F),
                PartPose.offset(0.0F, 14.0F, -6.5F));
        head.addOrReplaceChild("snout",
                CubeListBuilder.create().texOffs(0, 14).addBox(-2.0F, -1.0F, -8.0F, 4.0F, 3.0F, 2.0F),
                PartPose.ZERO);
        head.addOrReplaceChild("left_tusk",
                CubeListBuilder.create().texOffs(14, 14).addBox(2.0F, 0.0F, -8.0F, 1.0F, 2.0F, 1.0F),
                PartPose.ZERO);
        head.addOrReplaceChild("right_tusk",
                CubeListBuilder.create().texOffs(14, 14).addBox(-3.0F, 0.0F, -8.0F, 1.0F, 2.0F, 1.0F),
                PartPose.ZERO);
        head.addOrReplaceChild("left_ear",
                CubeListBuilder.create().texOffs(20, 14).addBox(3.0F, -5.0F, -2.0F, 2.0F, 2.0F, 1.0F),
                PartPose.ZERO);
        head.addOrReplaceChild("right_ear",
                CubeListBuilder.create().texOffs(20, 14).addBox(-5.0F, -5.0F, -2.0F, 2.0F, 2.0F, 1.0F),
                PartPose.ZERO);

        root.addOrReplaceChild("body",
                CubeListBuilder.create().texOffs(0, 22).addBox(-5.0F, -4.0F, -6.5F, 10.0F, 8.0F, 13.0F),
                PartPose.offset(0.0F, 14.0F, 0.0F));
        root.addOrReplaceChild("crest",
                CubeListBuilder.create().texOffs(30, 0).addBox(-1.0F, -6.0F, -5.0F, 2.0F, 2.0F, 10.0F),
                PartPose.offset(0.0F, 14.0F, 0.0F));

        root.addOrReplaceChild("front_left_leg",
                CubeListBuilder.create().texOffs(0, 45).addBox(-1.5F, 0.0F, -1.5F, 3.0F, 6.0F, 3.0F),
                PartPose.offset(3.0F, 18.0F, -4.0F));
        root.addOrReplaceChild("front_right_leg",
                CubeListBuilder.create().texOffs(0, 45).addBox(-1.5F, 0.0F, -1.5F, 3.0F, 6.0F, 3.0F),
                PartPose.offset(-3.0F, 18.0F, -4.0F));
        root.addOrReplaceChild("back_left_leg",
                CubeListBuilder.create().texOffs(0, 45).addBox(-1.5F, 0.0F, -1.5F, 3.0F, 6.0F, 3.0F),
                PartPose.offset(3.0F, 18.0F, 4.5F));
        root.addOrReplaceChild("back_right_leg",
                CubeListBuilder.create().texOffs(0, 45).addBox(-1.5F, 0.0F, -1.5F, 3.0F, 6.0F, 3.0F),
                PartPose.offset(-3.0F, 18.0F, 4.5F));

        root.addOrReplaceChild("tail",
                CubeListBuilder.create().texOffs(16, 45).addBox(-1.0F, -1.0F, 0.0F, 2.0F, 2.0F, 4.0F),
                PartPose.offsetAndRotation(0.0F, 14.0F, 6.0F, -0.55F, 0.0F, 0.0F));

        return LayerDefinition.create(mesh, 64, 64);
    }

    @Override
    public ModelPart root() {
        return root;
    }

    @Override
    public void setupAnim(FeralBoarEntity entity, float limbSwing, float limbSwingAmount,
                          float ageInTicks, float netHeadYaw, float headPitch) {
        head.yRot = netHeadYaw * Mth.DEG_TO_RAD;
        head.xRot = headPitch * Mth.DEG_TO_RAD;
        float stride = Mth.cos(limbSwing * 0.6662F) * 1.1F * limbSwingAmount;
        frontLeftLeg.xRot = stride;
        backRightLeg.xRot = stride;
        frontRightLeg.xRot = -stride;
        backLeftLeg.xRot = -stride;
        tail.yRot = Mth.sin(ageInTicks * 0.15F) * 0.15F;
    }
}
