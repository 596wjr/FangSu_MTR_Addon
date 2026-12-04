package com.fangsu.mixin;

import mtr.client.DynamicTrainModelLegacy;
import mtr.mappings.ModelMapper;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

import java.util.Map;

@Mixin(value = DynamicTrainModelLegacy.class, remap = false)
public interface LegacyTrainPartsAccessor {
    @Accessor("parts")
    Map<String, ModelMapper> fangsu$getParts();
}
