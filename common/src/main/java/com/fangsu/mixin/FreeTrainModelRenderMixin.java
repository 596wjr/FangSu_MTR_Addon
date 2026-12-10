package com.fangsu.mixin;

import com.fangsu.train.Mtr3FreeTrainModels;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import mtr.model.ModelTrainBase;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.resources.ResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ModelTrainBase.class)
public abstract class FreeTrainModelRenderMixin implements Mtr3FreeTrainModels.MeshOwner {
    @Unique private boolean fangsu$freeModel;

    @Override
    public void fangsu$enableFreeModel() {
        fangsu$freeModel = true;
    }

    @WrapOperation(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;Lmtr/data/NameColorDataBase;Lnet/minecraft/resources/ResourceLocation;IFFZIIZZZZZ)V",
            at = @At(value = "INVOKE", target = "Lmtr/model/ModelTrainBase;render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lmtr/model/ModelTrainBase$RenderStage;IFFFFIIZZ)V"))
    private void fangsu$renderFreeStage(ModelTrainBase model, PoseStack pose, VertexConsumer vertices, ModelTrainBase.RenderStage stage,
                                       int light, float leftX, float rightX, float leftZ, float rightZ, int car, int count,
                                       boolean headFirst, boolean details, Operation<Void> original,
                                       @Local(argsOnly = true) MultiBufferSource buffers, @Local(argsOnly = true) ResourceLocation texture,
                                       @Local(argsOnly = true, ordinal = 0) boolean opening,
                                       @Local(argsOnly = true, ordinal = 2) boolean lightsOn,
                                       @Local(argsOnly = true, ordinal = 0) float left, @Local(argsOnly = true, ordinal = 1) float right) {
        if (fangsu$freeModel) {
            Mtr3FreeTrainModels.renderStage(buffers, texture, stage, lightsOn, opening, left, right,
                    () -> original.call(model, pose, vertices, stage, light, leftX, rightX, leftZ, rightZ, car, count, headFirst, details));
        } else {
            original.call(model, pose, vertices, stage, light, leftX, rightX, leftZ, rightZ, car, count, headFirst, details);
        }
    }
}
