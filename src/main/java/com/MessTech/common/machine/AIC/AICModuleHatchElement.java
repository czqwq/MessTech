package com.MessTech.common.machine.AIC;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import net.minecraft.util.StatCollector;

import gregtech.api.interfaces.IHatchElement;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.util.IGTHatchAdder;

/**
 * AIC 的模块 hatch 元素，对应神锻 {@code MTEForgeOfGods.moduleElement}：
 * 结构里所有属于 {@link MTEAICModuleBase} 的模块机器都会被 {@link MTAIC#addModuleToMachineList}
 * 收进控制器的模块列表，而不是普通 I/O 仓。
 */
public enum AICModuleHatchElement implements IHatchElement<MTAIC> {

    Module(MTAIC::addModuleToMachineList, MTEAICModuleBase.class) {

        @Override
        public long count(MTAIC tileEntity) {
            return tileEntity.getModuleHatches()
                .size();
        }
    };

    private final List<Class<? extends IMetaTileEntity>> mteClasses;
    private final IGTHatchAdder<MTAIC> adder;

    @SafeVarargs
    AICModuleHatchElement(IGTHatchAdder<MTAIC> adder, Class<? extends IMetaTileEntity>... mteClasses) {
        this.mteClasses = Collections.unmodifiableList(Arrays.asList(mteClasses));
        this.adder = adder;
    }

    @Override
    public List<? extends Class<? extends IMetaTileEntity>> mteClasses() {
        return mteClasses;
    }

    @Override
    public IGTHatchAdder<? super MTAIC> adder() {
        return adder;
    }

    @Override
    public String getDisplayName() {
        // Enum.name() is final and already satisfies IHatchElement#name(); only the display text is localised.
        return StatCollector.translateToLocal("hatch_type_aic_module");
    }
}
