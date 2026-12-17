package com.fangsu.mixin;

import com.fangsu.escalator.EscalatorGuardCollision;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import java.util.List;

@Mixin(Entity.class)
abstract class EscalatorGuardCollisionMixin {
    @ModifyVariable(method = "collideBoundingBox", at = @At("HEAD"), argsOnly = true, ordinal = 0)
    private static List<VoxelShape> fangsu$guardCollision(List<VoxelShape> shapes, Entity entity, Vec3 movement,
                                                         AABB bounds, Level level) {
        return EscalatorGuardCollision.append(level, bounds.expandTowards(movement), shapes);
    }
}
