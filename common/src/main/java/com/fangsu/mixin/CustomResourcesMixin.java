package com.fangsu.mixin;

import com.fangsu.train.FunctionalCustomTrains;
import com.fangsu.train.Mtr3FreeTrainModels;
import com.fangsu.utils.ResourceUtil;
import com.google.gson.JsonObject;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import mtr.client.CustomResources;
import mtr.client.DoorAnimationType;
import mtr.client.DynamicTrainModel;
import mtr.client.DynamicTrainModelLegacy;
import net.minecraft.server.packs.resources.ResourceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

@Mixin(CustomResources.class)
public class CustomResourcesMixin {
    @WrapMethod(method = "readResource", remap = false)
    private static void fangsu$readTrainModel(ResourceManager manager, String path, Consumer<JsonObject> read, Operation<Void> original) {
        if (path.endsWith(".bbmodel")) {
            original.call(manager, path, (Consumer<JsonObject>) json -> Mtr3FreeTrainModels.read(manager, path, json, read));
        } else {
            original.call(manager, path, read);
        }
    }

    @WrapOperation(method = "lambda$reload$1", at = @At(value = "NEW", target = "Lmtr/client/DynamicTrainModel;"), remap = false)
    private static DynamicTrainModel fangsu$installFreeModel(JsonObject model, JsonObject properties, DoorAnimationType animation,
                                                            Operation<DynamicTrainModel> original, @Local(argsOnly = true, ordinal = 0) JsonObject trainConfig) {
        var prepared = Mtr3FreeTrainModels.prepare(properties, trainConfig);
        DynamicTrainModel result = original.call(model, prepared.properties(), animation);
        Mtr3FreeTrainModels.install(result, result.parts, prepared);
        return result;
    }

    @WrapOperation(method = "lambda$reload$1", at = @At(value = "NEW", target = "Lmtr/client/DynamicTrainModelLegacy;"), remap = false)
    private static DynamicTrainModelLegacy fangsu$installLegacyFreeModel(JsonObject model, JsonObject properties, DoorAnimationType animation,
                                                                        Operation<DynamicTrainModelLegacy> original, @Local(argsOnly = true, ordinal = 0) JsonObject trainConfig) {
        var prepared = Mtr3FreeTrainModels.prepare(properties, trainConfig);
        DynamicTrainModelLegacy result = original.call(model, prepared.properties(), animation);
        Mtr3FreeTrainModels.install(result, ((LegacyTrainPartsAccessor) result).fangsu$getParts(), prepared);
        return result;
    }

    @Inject(method = "reload", at = @At("TAIL"))
    private static void reload(ResourceManager manager, CallbackInfo ci) {
        if (ResourceUtil.isInitialized()) {
            FunctionalCustomTrains.init(manager);
        } else {
            com.fangsu.Main.LOGGER.debug("CustomResourcesMixin: ResourceUtil not initialized yet, skipping FunctionalCustomTrains.init (will be called later by MainClient.initResources)");
        }
    }
}
