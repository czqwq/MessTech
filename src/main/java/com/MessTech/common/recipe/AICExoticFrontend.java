package com.MessTech.common.recipe;

import java.util.Collections;
import java.util.List;

import net.minecraftforge.fluids.FluidStack;

import com.gtnewhorizons.modularui.api.math.Pos2d;

import codechicken.nei.PositionedStack;
import gregtech.api.recipe.BasicUIPropertiesBuilder;
import gregtech.api.recipe.NEIRecipePropertiesBuilder;
import gregtech.api.recipe.RecipeMapFrontend;
import gregtech.nei.GTNEIDefaultHandler;

/**
 * AIC 奇异模块 NEI：按 GT 大型页的既有做法（LargeNEIFrontend / ChemicalTwister 那一套）保持标准页宽，
 * 用高度容纳输入：9 列 × 9 行平铺两个等离子池（80 个输入 = 9 行），页宽 170、页高 251。
 * <p>
 * 坐标有两套：getter 返回页面可视坐标；prepareRecipe 里追加的 {@link PositionedStack} 由 NEI 画在
 * recipe 坐标系，二者相差 {@code GTNEIDefaultHandler.WINDOW_OFFSET} = (-5, -11)，平铺时统一减。
 */
public class AICExoticFrontend extends RecipeMapFrontend {

    /** 每行 9 格：80 个夸克胶子池输入 = 9 行，正好放进标准宽度 170 页。 */
    public static final int COLUMNS = 9;

    private static final int CIRCUIT_X = 6;
    private static final int CIRCUIT_Y = 8;
    private static final int GRID_X = 6;
    private static final int GRID_Y = 28;
    private static final int CELL = 18;
    private static final int OUTPUT_X = 148;
    private static final int OUTPUT_Y = 8;
    private static final int PAGE_SHIFT_X = -5;
    private static final int PAGE_SHIFT_Y = -11;

    public AICExoticFrontend(BasicUIPropertiesBuilder uiPropertiesBuilder,
        NEIRecipePropertiesBuilder neiPropertiesBuilder) {
        super(uiPropertiesBuilder, neiPropertiesBuilder);
    }

    @Override
    public List<Pos2d> getItemInputPositions(int itemInputCount) {
        return Collections.singletonList(new Pos2d(CIRCUIT_X, CIRCUIT_Y));
    }

    @Override
    public List<Pos2d> getFluidInputPositions(int fluidInputCount) {
        // 由 prepareRecipe 手动平铺。
        return Collections.emptyList();
    }

    @Override
    public List<Pos2d> getFluidOutputPositions(int fluidOutputCount) {
        return Collections.singletonList(new Pos2d(OUTPUT_X, OUTPUT_Y));
    }

    @Override
    public List<Pos2d> getItemOutputPositions(int itemOutputCount) {
        return Collections.emptyList();
    }

    @Override
    public void prepareRecipe(GTNEIDefaultHandler.CachedDefaultRecipe neiCachedRecipe) {
        int index = 0;
        for (FluidStack fluid : neiCachedRecipe.mRecipe.mFluidInputs) {
            final int col = index % COLUMNS;
            final int row = index / COLUMNS;
            neiCachedRecipe.mInputs.add(
                new PositionedStack(
                    Collections.singletonList(fluid),
                    GRID_X + col * CELL + PAGE_SHIFT_X,
                    GRID_Y + row * CELL + PAGE_SHIFT_Y,
                    true));
            index++;
        }
    }
}
