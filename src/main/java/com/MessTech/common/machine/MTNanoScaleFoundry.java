package com.MessTech.common.machine;

import static com.gtnewhorizon.gtnhlib.util.numberformatting.NumberFormatUtil.formatNumber;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.ofBlock;
import static com.gtnewhorizon.structurelib.structure.StructureUtility.transpose;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_NANOCHIP_ASSEMBLY_COMPLEX;
import static gregtech.api.enums.Textures.BlockIcons.OVERLAY_FRONT_NANOCHIP_ASSEMBLY_COMPLEX_ACTIVE;
import static gregtech.api.util.GTStructureUtility.ofFrame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import javax.annotation.Nullable;

import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;
import net.minecraft.util.StatCollector;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;
import net.minecraftforge.fluids.Fluid;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fluids.FluidStack;

import org.jetbrains.annotations.NotNull;

import com.MessTech.common.gui.MTNanoScaleFoundryGui;
import com.MessTech.common.items.MTNACComponentItems;
import com.MessTech.common.machine.Base.MTMultiThreadMachineBase;
import com.MessTech.common.machine.Base.MTProcessingLogic;
import com.MessTech.common.pattern.MachinePatternMetadata;
import com.MessTech.common.recipe.MTRecipeMaps;
import com.gtnewhorizon.structurelib.alignment.constructable.ISurvivalConstructable;
import com.gtnewhorizon.structurelib.structure.IStructureDefinition;
import com.gtnewhorizon.structurelib.structure.ISurvivalBuildEnvironment;
import com.gtnewhorizon.structurelib.structure.StructureDefinition;

import appeng.api.networking.IGrid;
import appeng.me.GridAccessException;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;
import goodgenerator.items.GGMaterial;
import gregtech.api.casing.Casings;
import gregtech.api.enums.HatchElement;
import gregtech.api.enums.Materials;
import gregtech.api.enums.SoundResource;
import gregtech.api.interfaces.ITexture;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.interfaces.tileentity.RecipeMapWorkable;
import gregtech.api.logic.ProcessingLogic;
import gregtech.api.metatileentity.MetaTileEntity;
import gregtech.api.metatileentity.implementations.MTEHatchInput;
import gregtech.api.metatileentity.implementations.MTEHatchInputBus;
import gregtech.api.metatileentity.implementations.MTEHatchInputBusCompressed;
import gregtech.api.metatileentity.implementations.MTEHatchInputDebug;
import gregtech.api.metatileentity.implementations.MTEHatchMultiInput;
import gregtech.api.modularui2.GTGuiTextures;
import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.check.CheckRecipeResult;
import gregtech.api.recipe.check.CheckRecipeResultRegistry;
import gregtech.api.recipe.check.SingleRecipeCheck;
import gregtech.api.recipe.metadata.BoardProcessingModuleFluidKey;
import gregtech.api.recipe.metadata.NanochipAssemblyMatrixTierKey;
import gregtech.api.render.TextureFactory;
import gregtech.api.structure.error.StructureError;
import gregtech.api.util.FluidEjectionHelper;
import gregtech.api.util.GTRecipe;
import gregtech.api.util.GTUtility;
import gregtech.api.util.HatchElementBuilder;
import gregtech.api.util.ItemEjectionHelper;
import gregtech.api.util.MultiblockTooltipBuilder;
import gregtech.api.util.ParallelHelper;
import gregtech.api.util.shutdown.ShutDownReasonRegistry;
import gregtech.common.tileentities.machines.IDualInputHatch;
import gregtech.common.tileentities.machines.IDualInputInventory;
import gregtech.common.tileentities.machines.MTEHatchCraftingInputME;
import gregtech.common.tileentities.machines.MTEHatchInputBusME;
import gregtech.common.tileentities.machines.MTEHatchInputME;
import mcp.mobius.waila.api.IWailaConfigHandler;
import mcp.mobius.waila.api.IWailaDataAccessor;
import mcp.mobius.waila.api.SpecialChars;
import mcp.mobius.waila.overlay.tooltiprenderers.TTRenderStack;
import tectech.thing.CustomItemList;

/**
 * Nano-Scale Foundry: AIO machine that aggregates all NAC processing in one multiblock.
 */
public class MTNanoScaleFoundry extends MTMultiThreadMachineBase<MTNanoScaleFoundry>
    implements ISurvivalConstructable, RecipeMapWorkable, MachinePatternMetadata.PoolSelector {

    private final Map<String, BoardTankState> boardTanks = new HashMap<>();
    private final Map<String, NanoScaleRecipeLock> recipeLocks = new HashMap<>();
    // Only the routing is cached. Stack references stay live until GT settles this window.
    private Map<Integer, ArrayList<DualInputBinding>> buffersByCircuit;
    private Map<Integer, ArrayList<MTEHatchInputBus>> busesByCircuit;
    private final Map<IGrid, Map<GTUtility.ItemId, ItemStack>> meItemSnapshots = new IdentityHashMap<>();
    private final Map<IGrid, Map<GTUtility.FluidId, FluidStack>> meFluidSnapshots = new IdentityHashMap<>();

    @Override
    public void startRecipeProcessing() {
        clearInputRoutes();
        super.startRecipeProcessing();
    }

    @Override
    public void endRecipeProcessing() {
        try {
            super.endRecipeProcessing();
        } finally {
            clearInputRoutes();
        }
    }

    private void clearInputRoutes() {
        buffersByCircuit = null;
        busesByCircuit = null;
        meItemSnapshots.clear();
        meFluidSnapshots.clear();
    }

    /** Whether an Astral Array Fabricator has been consumed to unlock the one-step circuit pool mode. */
    private boolean astralArrayUnlocked = false;

    /** Mode 0: the 11 NAC pool threads run side by side (default). */
    public static final int MODE_THREADS = 0;

    /**
     * Mode 1: threads off, the main thread runs one one-step circuit pool recipe selected by an input bus circuit
     * slot.
     */
    public static final int MODE_ONE_STEP_CIRCUIT_POOL = 1;

    // region Structure piece offsets
    private static final int HORIZONTAL_OFFSET = 16;
    private static final int VERTICAL_OFFSET = 55;
    private static final int DEPTH_OFFSET = 12;
    // endregion

    // region Structure definition
    protected static final String STRUCTURE_PIECE_MAIN = "main";

    // spotless:off
    @SuppressWarnings("SpellCheckingInspection")
    private static final String[][] structure_string = new String[][]{
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","               A                ","                                ","                                ","               A                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","               B                ","              AB                ","               B                ","               B                ","              AB                ","               B                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","               B                ","              AB                ","               B                ","               B                ","              AB                ","               B                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","              BB                ","             ABB                ","              BB                ","              BB                ","             ABB                ","              BB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","              BB                ","             ABB                ","              BB                ","              BB                ","             ABB                ","              BB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","             BBB                ","            ABBB                ","             BBB                ","             BBB                ","            ABBB                ","             BBB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","             BBB                ","            AB B                ","             B B                ","             B B                ","            AB B                ","             BBB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                  A             ","                                ","                                ","            BBBB                ","           ABB B  A             ","            BB B                ","            BB B                ","           ABB B                ","            BBBB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                  B             ","                  B             ","                  BA            ","                  B             ","                  B             ","            BBBB  B             ","           AB  B  BA            ","            B  B  B             ","            B  B  B             ","           AB  B                ","            BBBB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                A               ","                                ","                  B             ","                A B             ","                  BA            ","                  B             ","                  B             ","           BBBBB  B             ","          ABB  B  BA            ","           BB  BEEB             ","           BB  B  B             ","          ABB  B                ","           BBBBB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                B               ","               AB               ","                B               ","                B BB            ","               AB BB            ","                B BBA           ","                  BB            ","                  BB            ","           BBBBB  BB            ","          AB   B  BBA           ","           B   B  BB            ","           B   B  BB            ","          AB   B                ","           BBBBB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                B               ","               AB               ","                B               ","                B BB            ","               AB BB            ","                B BBA           ","                  BB            ","                  BB            ","          BBBBBB  BB            ","         ABCCCCB  BBA           ","          BCCCCB  BB            ","          BCCCCB  BB            ","         ABCCCCB                ","          BBBBBB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                B               ","               AB               ","                B               ","                B BBB           ","               ABEBBB           ","                B BBBA          ","                  BBB           ","                  BBB           ","          BBBBBB  BBB           ","         ABCCCCB  BBBA          ","          BCCCCB  BBB           ","          BCCCCB  BBB           ","         ABCCCCB                ","          BBBBBB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                B               ","               AB               ","                B               ","                B BBB           ","               AB BBB           ","                B BBBA          ","                  BBB           ","                  BBB           ","          BBBBBB  BBB           ","         ABCCCCB  BBBA          ","          BCCCCB  BBB           ","          BCCCCB  BBB           ","         ABCCCCB                ","          BBBBBB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","               BB               ","              ABB               ","               BB               ","               BB BBBB          ","              ABB BBBB          ","               BB BBBBA         ","                  BBBB          ","                  BBBB          ","          BBBBBB  BBBB          ","         ABCCCCB  BBBBA         ","          BCCCCB  BBBB          ","          BCCCCB  BBBB          ","         ABCCCCB                ","          BBBBBB                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","               BB               ","              ABB               ","               BB               ","               BB BBBB          ","              ABB BBBB          ","               BB BBBBA         ","                  BBBB          ","                  BBBB          ","          BBBBB   BBBB          ","         ABCCCC   BBBBA         ","          BCCCC   BBBB          ","          BCCCC   BBBB          ","         ABCCCC                 ","          BBBBB                 ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","               BB               ","              ABB               ","               BB               ","               BB BBBBB         ","              ABB CCCBB         ","               BB CCCBBA        ","               E  CCCBB         ","               E  CCCBB         ","          BBBBBE  CCCBB         ","         ABCCCC   CCCBBA        ","          BCCCC   CCCBB         ","          BCCCC   BBBBB         ","         ABCCCC                 ","          BBBBB                 ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","               BB               ","              ABB               ","               BB               ","               BB BBBBB         ","              ABB CCCBB         ","               BB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBB   CCCBB         ","         ABCCCC   CCCBBA        ","          BCCCC   CCCBB         ","          BCCCC   BBBBB         ","         ABCCCC                 ","          BBBBB                 ","           A                    ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","              BBB               ","             ABBB A             ","              BBB               ","              BBB BBBBB         ","             ABBB CCCBB         ","              BBB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBB   CCCBB         ","         ABCCCC   CCCBBA        ","          BCCCCEEECCCBB         ","          BCCCC   BBBBB         ","         ABCCCC                 ","          BBBBB                 ","           A                    ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","              BBB               ","             ABBB A             ","              BBB               ","          A   BBB BBBBB         ","             ABBB CCCBB         ","              BBB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBB   CCCBB         ","         ABCCCC   CCCBBA        ","          BCCCC   CCCBB         ","          BCCCC   BBBBB         ","         ABCCCC                 ","          BBBBB                 ","           A                    ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","              BBB               ","             ABBB A             ","          B   BBB               ","         ABEEEBBB BBBBB         ","          B  ABBB CCCBB         ","              BBB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBB   CCCBB         ","         ABCCCC   CCCBBA        ","          BCCCC   CCCBB         ","          BCCCC   BBBBB         ","         ABCCCC                 ","          BBBBB                 ","           A                    ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","              BBB A             ","             ABBB BB            ","          B   BBB               ","         AB   BBB BBBBB         ","          B  ABBBECCCBB         ","              BBB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBB   CCCBB         ","         ABCCCC   CCCBBA        ","          BCCCC   CCCBB         ","          BCCCC   BBBBB         ","         ABCCCC    A            ","          BBBBB                 ","           A                    ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","             BBBB A             ","            ABCCC BB            ","         BB  BCCC  E            ","        ABB  BCCC BBBBB         ","         BB ABCCC CCCBB         ","             BBBB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBB   CCCBB         ","         ABCCCC   CCCBBA        ","          BCCCC   CCCBB         ","          BCCCC   BBBBB         ","         ABCCCC    A            ","          BBBBB                 ","           A A                  ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","             AA                 ","            ABBBB A             ","            ABCCC BB            ","         BB  BCCC               ","        ABB  BCCC BBBBB         ","         BB ABCCC CCCBB         ","             BBBB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBBB  CCCBB         ","         ABCCCCB  CCCBBA        ","          BCCCCB  CCCBB         ","          BCCCCB  BBBBB         ","         ABCCCCB   A            ","          BBBBBB                ","           A A                  ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","              A   A             ","             BBBB BB            ","            ABCCC BB            ","         BB  BCCC               ","        ABB  BCCC BBBBB         ","         BB ABCCC CCCBB         ","             BBBB CCCBBA        ","              E   CCCBB         ","              E   CCCBB         ","          BBBBBB  CCCBB         ","         ABCCCCBEECCCBBA        ","          BCCCCB  CCCBB         ","          BCCCCB  BBBBB         ","         ABCCCCB   A            ","          BBBBBB                ","           A A                  ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","              AA  A             ","             BBBB BB            ","            ABCCC BB            ","         BB  BCCCEE             ","        ABBEEBCCC BBBBB         ","         BB ABCCC CCCBB         ","             BBBB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBBB  CCCBB         ","         ABCCCCB  CCCBBA        ","          BCCCCB  CCCBBA        ","          BCCCCB  BBBBBA        ","         ABCCCCB  AAAAA         ","          BBBBBB                ","           A A                  ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","              A   A             ","             BBBB BB            ","            ABCCC BB            ","         BB  BCCC               ","        ABB  BCCC BBBBB         ","         BB ABCCC CCCBB         ","             BBBB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBBB  CCCBB         ","         ABCCCCB  CCCBBA        ","          BCCCCB  CCCBB         ","          BCCCCB  BBBBB         ","         ABCCCCB  A  A          ","         ABBBBBB                ","          AAAAA                 ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","              A   A             ","             BBBB BB            ","             BCCC BB            ","         BB ABCCC               ","        ABB  BCCC BBBBB         ","         BB ABCCC CCCBB         ","             BBBB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBBB  CCCBB         ","         ABCCCCB  CCCBBA        ","          BCCCCB  CCCBB         ","         ABCCCCB  BBBBB         ","          BCCCCB  A  A          ","          BBBBBB                ","            A A                 ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","              A   A             ","             BBBB BB            ","             BCCC BB            ","         BB  BCCC               ","        ABB ABCCC BBBBB         ","         BB ABCCC CCCBB         ","           AABBBB CCCBBA        ","                  CCCBB         ","                  CCCBB         ","          BBBBBB  CCCBB         ","         ABCCCCB  CCCBBA        ","         ABCCCCB  CCCBB         ","          BCCCCB  BBBBB         ","          BCCCCB  A             ","          BBBBBB                ","            A A                 ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","              A   AA            ","             BBBBBBBA           ","             BCCC BBBA          ","         BBBBBCCC BBBBA         ","        ABBBBBCCC BBBBBA        ","         BBBBBCCC CCCBBA        ","          ABBBBBBBCCCBBA        ","           B  B   CCCBB         ","           B  B   CCCBB         ","          BBBBBB  CCCBB         ","         ABCCCCB  CCCBBA        ","          BCCCCB  CCCBB         ","          BCCCCBBBBBBBB         ","          BCCCCBBBABBB          ","          BBBBBBBBAB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","              A   A             ","             BBBBBBB            ","           BB   B   BB          ","         BB           B         ","        ABB           B         ","         BB           B         ","         AB           BA        ","          B           B         ","          B           B         ","          B           B         ","         AB           BA        ","          B           B         ","          B           B         ","          B           B         ","          BBBBB     BB          ","             BB   BB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","              AAA A             ","             BBBBBBB            ","           BB   B   BB          ","         BB     B     B         ","        ABB           B         ","        AB             B        ","        AB             BA       ","         B             B        ","         BBB         BBB        ","         B             B        ","        AB             BA       ","         B             B        ","          B           B         ","          B           B         ","          BBB       BB          ","             BB   BB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","              A   A             ","             BBBBBBB            ","           BB       BB          ","         BB     B     B         ","         BB     B     B         ","         B      E      B        ","        AB    EEEEE    BA       ","         B    E   E    B        ","         B BBEE   EEBB B        ","         B    E   E    B        ","        AB    EEEEE    BA       ","         B      E      B        ","          B     B     B         ","          B     B     B         ","          BBB   B   BB          ","             BBBBBBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","              A   A             ","             BBBBBBB            ","           BB       BB          ","          B           B         ","         B             B        ","         B      B      B        ","        B       B       B       ","       AB               BA      ","        B               B       ","        B   BB     BB   B       ","        B               B       ","       AB               BA      ","        B       B       B       ","         B      B      B        ","         B             B        ","          B           B         ","           BB       BB          ","             BBBBBBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","              A   A             ","             BBFBFBB            ","           FB       BF          ","          B           B         ","         F             F        ","         B             B        ","        B       B       B       ","       AB       B       BA      ","        F               F       ","        B    BB   BB    B       ","        F               F       ","       AB       B       BA      ","        B       B       B       ","         B             B        ","         F             F        ","          B           B         ","           FB       BF          ","             BBFBFBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","              A   A             ","             BBFBFBB            ","           FB       BF          ","          B           B         ","         F             F        ","         B             B        ","        B               B       ","       AB       B       BA      ","        F      EBE      F       ","        B     BBBBB     B       ","        F      EBE      F       ","       AB       B       BA      ","        B               B       ","         B             B        ","         F             F        ","          B           B         ","           FB       BF          ","             BBFBFBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","              A   A             ","             BBFBFBB            ","           FB       BF          ","          B           B         ","         F             F        ","         B             B        ","        B               B       ","       AB               BA      ","        F      BBB      F       ","        B      BBB      B       ","        F      BBB      F       ","       AB               BA      ","        B               B       ","         B             B        ","         F             F        ","          B           B         ","           FB       BF          ","             BBFBFBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","              A   A             ","             BBFBFBB            ","           FB       BF          ","          B           B         ","         F             F        ","         B             B        ","        B               B       ","       AB               BA      ","        F      EAE      F       ","        B      ABA      B       ","        F      EAE      F       ","       AB               BA      ","        B               B       ","         B             B        ","         F             F        ","          B           B         ","           FB       BF          ","             BBFBFBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","              A   A             ","             BBBBBBB            ","           BB       BB          ","          B           B         ","         B             B        ","         B             B        ","        B               B       ","       AB               BA      ","        B       E       B       ","        B      AAA      B       ","        B      EAE      B       ","       AB               BA      ","        B               B       ","         B             B        ","         B             B        ","          B           B         ","           BB       BB          ","             BBBBBBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","              A   A             ","             BBBBBBB            ","           BB       BB          ","          B           B         ","         B             B        ","        B               B       ","        B               B       ","       B                 B      ","      AB                 BA     ","       B        A        B      ","       B       AAA       B      ","       B        A        B      ","      AB                 BA     ","       B                 B      ","        B               B       ","        B               B       ","         B             B        ","          B           B         ","           BB       BB          ","             BBBBBBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","              A   A             ","             B     B            ","           FB       BF          ","          B           B         ","         B             B        ","        F               F       ","        B               B       ","       B                 B      ","      AB                 BA     ","       F                 F      ","       B        ~        B      ","       F                 F      ","      AB                 BA     ","       B                 B      ","        B               B       ","        F               F       ","         B             B        ","          B           B         ","           FB       BF          ","             BBFBFBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","              A   A             ","             B     B            ","           FB       BF          ","          B           B         ","         B             B        ","        F               F       ","        B               B       ","       B                 B      ","      AB                 BA     ","       F                 F      ","       B                 B      ","       F                 F      ","      AB                 BA     ","       B                 B      ","        B               B       ","        F               F       ","         B             B        ","          B           B         ","           FB       BF          ","             BBFBFBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","              A   A             ","             B     B            ","           FB       BF          ","          B           B         ","         BHHH       HHHB        ","        F HHH       HHH F       ","        B HHH       HHH B       ","       B                 B      ","      AB                 BA     ","       F                 F      ","       B                 B      ","       F                 F      ","      AB                 BA     ","       B                 B      ","        B HHH       HHH B       ","        F HHH       HHH F       ","         BHHH       HHHB        ","          B           B         ","           FB       BF          ","             BBFBFBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","              A   A             ","             B     B            ","           BB       BB          ","          B           B         ","         BHHH       HHHB        ","        B HCH       HCH B       ","        B HHH       HHH B       ","       B                 B      ","      AB                 BA     ","       B                 B      ","       B                 B      ","       B                 B      ","      AB                 BA     ","       B                 B      ","        B HHH       HHH B       ","        B HCH       HCH B       ","         BHHH       HHHB        ","          B           B         ","           BB       BB          ","             BBBBBBB            ","              A   A             ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","             BB   BB            ","           BBB     BBB          ","          BB         BB         ","         B B         B B        ","        B HHH       HHH B       ","       BBBHCH       HCHBBB      ","       B  HHH       HHH  B      ","      BBBBB              BB     ","      B                   B     ","      B                   B     ","      B                   B     ","      B                   B     ","      B                   B     ","      BB                 BB     ","       B  HHH       HHH  B      ","       BBBHCH       HCHBBB      ","        B HHH       HHH B       ","         B B         B B        ","          BB         BB         ","           BBB     BBB          ","             BBBBBBB            ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","             BB   BB            ","           BB       BB          ","          B           B         ","         B             B        ","        B HHH       HHH B       ","       B  HCH       HCH  B      ","       B  HHH       HHH  B      ","      B                   B     ","      B                   B     ","      B                   B     ","      B                   B     ","      B                   B     ","      B                   B     ","      B                   B     ","       B  HHH       HHH  B      ","       B  HCH       HCH  B      ","        B HHH       HHH B       ","         B             B        ","          B           B         ","           BB       BB          ","             BBBBBBB            ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","             BBBBBBB            ","           BBFFFFFFFBB          ","          BFFFFFFFFFFFB         ","         BFFFFFFFFFFFFFB        ","        BFHHHFFFFFFFHHHFB       ","       BFFHCHFFFFFFFHCHFFB      ","       BFFHHHFFFFFFFHHHFFB      ","      BFFFFFFDDDDDDDFFFFFFB     ","      BFFFFFFDAAAAADFFFFFFB     ","      BFFFFFFDAGGGADFFFFFFB     ","      BFFFFFFDAGGGADFFFFFFB     ","      BFFFFFFDAGGGADFFFFFFB     ","      BFFFFFFDAAAAADFFFFFFB     ","      BFFFFFFDDDDDDDFFFFFFB     ","       BFFHHHFFFFFFFHHHFFB      ","       BFFHCHFFFFFFFHCHFFB      ","        BFHHHFFFFFFFHHHFB       ","         BFFFFFFFFFFFFFB        ","          BFFFFFFFFFFFB         ","           BBFFFFFFFBB          ","             BBBBBBB            ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","             BBBBBBB            ","           BB  B B  BB          ","          B    B B    B         ","         B     B B     B        ","        B      B B      B       ","       B   BBBBB BBBBB   B      ","       B   B   B B   B   B      ","      B    B AAAAAAA B    B     ","      B    B AAAAAAA B    B     ","      BBBBBBBAAGGGAABBBBBBB     ","      B      AAGGGAA      B     ","      BBBBBBBAAGGGAABBBBBBB     ","      B    B AAAAAAA B    B     ","      B    B AAAAAAA B    B     ","       B   B   B B   B   B      ","       B   BBBBB BBBBB   B      ","        B      B B      B       ","         B     B B     B        ","          B    B B    B         ","           BB  B B  BB          ","             BBBBBBB            ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},
        {"                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                ","                                "},

    };
    // spotless:on

    private static final IStructureDefinition<MTNanoScaleFoundry> STRUCTURE_DEFINITION = StructureDefinition
        .<MTNanoScaleFoundry>builder()
        .addShape(STRUCTURE_PIECE_MAIN, transpose(structure_string))
        .addElement(
            'H',
            HatchElementBuilder.<MTNanoScaleFoundry>builder()
                .atLeast(
                    HatchElement.InputBus,
                    HatchElement.OutputBus,
                    HatchElement.InputHatch,
                    HatchElement.OutputHatch)
                .casingIndex(Casings.NanochipMeshInterfaceCasing.textureId)
                .hint(1)
                .buildAndChain(
                    ofBlock(
                        Casings.NanochipMeshInterfaceCasing.getBlock(),
                        Casings.NanochipMeshInterfaceCasing.getBlockMeta())))
        .addElement('A', Casings.NanochipMeshInterfaceCasing.asElement())
        .addElement('B', Casings.NanochipReinforcementCasing.asElement())
        .addElement('C', Casings.NanochipComputationalMatrixCasing.asElement())
        .addElement('D', Casings.NanochipFirewallProjectionCasing.asElement())
        .addElement('E', ofFrame(Materials.Naquadah))
        .addElement('F', Casings.NanochipComplexGlass.asElement())
        .addElement(
            'G',
            HatchElementBuilder.<MTNanoScaleFoundry>builder()
                .atLeast(HatchElement.Energy.or(HatchElement.ExoticEnergy))
                .hint(2)
                .casingIndex(Casings.NanochipComputationalMatrixCasing.textureId)
                .buildAndChain(
                    ofBlock(
                        Casings.NanochipComputationalMatrixCasing.getBlock(),
                        Casings.NanochipComputationalMatrixCasing.getBlockMeta())))
        .build();
    // endregion

    public MTNanoScaleFoundry(int aID, String aName, String aNameRegional) {
        super(aID, aName, aNameRegional);
        initThreads();
    }

    public MTNanoScaleFoundry(String aName) {
        super(aName);
        initThreads();
    }

    /** Both sides must build the same widgets before the server sends the unlock state. */
    @Override
    protected MTNanoScaleFoundryGui getGui() {
        MTNanoScaleFoundryGui gui = new MTNanoScaleFoundryGui(this);
        gui.withMachineModeIcons(
            GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_SEPARATOR,
            GTGuiTextures.OVERLAY_BUTTON_MACHINEMODE_SINGULARITY);
        return gui;
    }

    public static String getLocalizedThreadName(String internalName) {
        if (internalName == null || internalName.isEmpty()) return internalName;
        return StatCollector.translateToLocal("machine.nanoscale.thread." + internalName.toLowerCase(Locale.ROOT));
    }

    private void initThreads() {
        if (getThreadCount() > 0) return;

        addThread("Conversion").setCircuitNumber(1)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundryConversionRecipes);
        addThread("AssemblyMatrix").setCircuitNumber(2)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundryAssemblyMatrixRecipes);
        addThread("SMDProcessor").setCircuitNumber(3)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundrySMDProcessorRecipes);
        addThread("BoardProcessor").setCircuitNumber(4)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundryBoardProcessorRecipes);
        boardTanks.put("BoardProcessor", new BoardTankState());
        addThread("EtchingArray").setCircuitNumber(5)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundryEtchingArrayRecipes);
        addThread("CuttingChamber").setCircuitNumber(6)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundryCuttingChamberRecipes);
        addThread("WireTracer").setCircuitNumber(7)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundryWireTracerRecipes);
        addThread("SuperconductorSplitter").setCircuitNumber(8)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundrySuperconductorSplitterRecipes);
        addThread("OpticalOrganizer").setCircuitNumber(9)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundryOpticalOrganizerRecipes);
        addThread("EncasementWrapper").setCircuitNumber(10)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundryEncasementWrapperRecipes);
        addThread("BiologicalCoordinator").setCircuitNumber(11)
            .setRecipeMap(MTRecipeMaps.nanoScaleFoundryBiologicalCoordinatorRecipes);
    }

    @Override
    public int getMaxThreadCount() {
        // The 11 normal NAC pools. The one-step circuit pool is not a thread any more: it is machine mode 1.
        return 11;
    }

    @Override
    protected String getDefaultThreadName(int index) {
        return switch (index) {
            case 0 -> "Conversion";
            case 1 -> "AssemblyMatrix";
            case 2 -> "SMDProcessor";
            case 3 -> "BoardProcessor";
            case 4 -> "EtchingArray";
            case 5 -> "CuttingChamber";
            case 6 -> "WireTracer";
            case 7 -> "SuperconductorSplitter";
            case 8 -> "OpticalOrganizer";
            case 9 -> "EncasementWrapper";
            case 10 -> "BiologicalCoordinator";
            default -> "Thread_" + index;
        };
    }

    // region Machine modes
    // Mode 0 (default) runs the 11 NAC pool threads; an Astral Array unlocks mode 1 (main thread, one pool recipe),
    // switched only while idle, retaining paused work-thread tasks.

    @Override
    public int totalMachineMode() {
        return 2;
    }

    @Override
    public String getMachineModeName(int mode) {
        return mode == MODE_ONE_STEP_CIRCUIT_POOL
            ? StatCollector.translateToLocal("machine.nanoscale.mode.onestepcircuitpool")
            : StatCollector.translateToLocal("machine.nanoscale.mode.threads");
    }

    /** GT also uses supportsMachineModeSwitch() while building the terminal, before the first sync. */
    public boolean isAstralArrayUnlocked() {
        return astralArrayUnlocked;
    }

    @Override
    public boolean canButtonSwitchMode() {
        return astralArrayUnlocked && !isMachineActive();
    }

    /**
     * Refuses the switch while active and mode 1 without the Astral Array. Unfinished work-thread tasks remain
     * paused while mode 1 runs and resume when the player switches back.
     */
    @Override
    public void setMachineMode(int index) {
        if (index == machineMode || index < 0 || index >= totalMachineMode()) return;
        // The client receives the accepted index from GT's machineMode sync, even while already active.
        if (getBaseMetaTileEntity() != null && getBaseMetaTileEntity().isClientSide()) {
            machineMode = index;
            return;
        }
        if (index == MODE_ONE_STEP_CIRCUIT_POOL && !astralArrayUnlocked) return;
        if (isMachineActive()) return;
        super.setMachineMode(index);
        // Hatches cache their filters, including across chunk reloads. Refresh them even when the machine is idle.
        for (MTEHatchInputBus bus : GTUtility.filterValidMTEs(mInputBusses)) bus.mRecipeMap = getRecipeMap();
        for (MTEHatchInput hatch : GTUtility.filterValidMTEs(mInputHatches)) setHatchRecipeMap(hatch);
        markDirty();
    }

    /**
     * Whether the controller reports as running: mode 0 cycles every second while it may work, so it is active
     * whenever switched on, mode 1 only while it runs a main-thread recipe. Gates mode changes.
     */
    public boolean isMachineActive() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        return base != null && base.isActive();
    }

    /**
     * The screwdriver switches modes (as MTChemicalTwister / MTComputingCenter do), refused while the machine is
     * active.
     */
    @Override
    public void onScrewdriverRightClick(ForgeDirection side, EntityPlayer aPlayer, float aX, float aY, float aZ,
        ItemStack aTool) {
        int next = nextMachineMode();
        if (next == MODE_ONE_STEP_CIRCUIT_POOL && !astralArrayUnlocked) {
            chat(aPlayer, "machine.nanoscale.require_astral");
            return;
        }
        if (isMachineActive()) {
            chat(aPlayer, "machine.nanoscale.cannot_switch_active");
            return;
        }
        setMachineMode(next);
        if (aPlayer != null) {
            aPlayer.addChatMessage(
                new ChatComponentText(
                    EnumChatFormatting.AQUA + "Mode: " + getMachineModeName(machineMode) + EnumChatFormatting.RESET));
        }
    }

    private static void chat(EntityPlayer aPlayer, String langKey) {
        if (aPlayer == null) return;
        aPlayer.addChatMessage(new ChatComponentText(EnumChatFormatting.RED + StatCollector.translateToLocal(langKey)));
    }

    // endregion

    @Override
    public IStructureDefinition<MTNanoScaleFoundry> getStructureDefinition() {
        return STRUCTURE_DEFINITION;
    }

    @Override
    public void checkMachine(IGregTechTileEntity aBaseMetaTileEntity, ItemStack aStack, List<StructureError> errors) {
        if (!checkPiece(STRUCTURE_PIECE_MAIN, HORIZONTAL_OFFSET, VERTICAL_OFFSET, DEPTH_OFFSET, errors)) return;
        checkHasAnyInput(errors);
        checkHasAnyOutput(errors);
        checkHasAnyEnergy(errors);
    }

    @Override
    public RecipeMap<?> getRecipeMap() {
        // There is no controller-wide pool in threaded mode. A global map also filters unrelated GT input buses.
        return machineMode == MODE_ONE_STEP_CIRCUIT_POOL ? MTRecipeMaps.oneStepCircuitPoolRecipes : null;
    }

    @Override
    public RecipeMap<?> getPatternRecipeMap(int circuit) {
        if (machineMode == MODE_ONE_STEP_CIRCUIT_POOL) {
            return circuit >= 1 && circuit <= 9 ? MTRecipeMaps.oneStepCircuitPoolRecipes : null;
        }
        for (WorkThread thread : getThreads()) {
            if (thread.getCircuitNumber() == circuit) return thread.getRecipeMap();
        }
        return null;
    }

    /** Both modes use the selected input source's circuit, never the controller slot. */
    @Override
    protected boolean canUseControllerSlotForRecipe() {
        return false;
    }

    @Override
    public Collection<RecipeMap<?>> getAvailableRecipeMaps() {
        return Arrays.asList(
            MTRecipeMaps.nanoScaleFoundryConversionRecipes,
            MTRecipeMaps.nanoScaleFoundryAssemblyMatrixRecipes,
            MTRecipeMaps.nanoScaleFoundrySMDProcessorRecipes,
            MTRecipeMaps.nanoScaleFoundryBoardProcessorRecipes,
            MTRecipeMaps.nanoScaleFoundryEtchingArrayRecipes,
            MTRecipeMaps.nanoScaleFoundryCuttingChamberRecipes,
            MTRecipeMaps.nanoScaleFoundryWireTracerRecipes,
            MTRecipeMaps.nanoScaleFoundrySuperconductorSplitterRecipes,
            MTRecipeMaps.nanoScaleFoundryOpticalOrganizerRecipes,
            MTRecipeMaps.nanoScaleFoundryEncasementWrapperRecipes,
            MTRecipeMaps.nanoScaleFoundryBiologicalCoordinatorRecipes,
            MTRecipeMaps.oneStepCircuitPoolRecipes);
    }

    @Override
    public boolean shouldDisplayCheckRecipeResult() {
        // Mode 1's shared pipeline gives a real "no recipe / processing" line; mode 0's per-thread rows already show
        // active/idle (polled every second).
        return machineMode == MODE_ONE_STEP_CIRCUIT_POOL;
    }

    @Override
    public boolean hasRunningText() {
        // Mode 1 has its own "machine main thread running" line, mode 0 the per-thread rows; a generic "Running..."
        // would say nothing.
        return false;
    }

    @Override
    public CheckRecipeResult checkProcessing() {
        IGregTechTileEntity base = getBaseMetaTileEntity();
        if (!mMachine || base == null || !base.isAllowedToWork()) {
            mMaxProgresstime = 0;
            mProgresstime = 0;
            lEUt = 0;
            return CheckRecipeResultRegistry.NO_RECIPE;
        }

        consumeAstralArrayFromBuses();

        if (machineMode == MODE_ONE_STEP_CIRCUIT_POOL) {
            if (!astralArrayUnlocked) {
                // Defensive repair: mode 1 cannot exist without the array. The wire cutter refuses to take it while
                // mode 1 runs and switches to mode 0 on success, so this only catches a slipped-in state;
                // setMachineMode is refused while active, hence the direct field write. Mode 0 never uses the logic,
                // so nothing is cached.
                setMachineMode(MODE_THREADS);
                if (machineMode == MODE_ONE_STEP_CIRCUIT_POOL) {
                    machineMode = MODE_THREADS;
                }
            } else {
                // Main-thread mode: the shared pipeline runs one pool recipe; MTProcessingLogic#findRecipeMatches
                // resolves that page itself (the pool recipes are fake, so the shared lookup never sees them).
                CheckRecipeResult result = super.checkProcessing();
                if (!result.wasSuccessful()) lEUt = 0;
                return result;
            }
        }

        // Keep mode 0 on a one-second GT cycle. checkRecipe() calls startRecipeProcessing() before this method and
        // endRecipeProcessing() after it, so ME buses/hatches snapshot and commit correctly; all thread input reads and
        // consumption happen inside that wrapper.
        mEfficiency = 10000;
        mEfficiencyIncrease = 10000;
        mMaxProgresstime = getMainThreadInterval();
        mProgresstime = 0;

        tickThreadScheduler(base, 0);
        updateSlots();

        long totalEUt = getTotalThreadEUt();
        lEUt = -totalEUt;
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    @Override
    public void setRecipeLocking(boolean enabled) {
        super.setRecipeLocking(enabled);
        if (!enabled) recipeLocks.clear();
        if (getBaseMetaTileEntity() != null && getBaseMetaTileEntity().isServerSide()) markDirty();
    }

    private NanoScaleRecipeLock lockFor(RecipeMap<?> map) {
        return isRecipeLockingEnabled() ? recipeLocks.get(map.unlocalizedName) : null;
    }

    public boolean hasMissingRecipeLock() {
        if (!isRecipeLockingEnabled() || recipeLocks.isEmpty()) return false;
        if (machineMode == MODE_ONE_STEP_CIRCUIT_POOL) return missingLock(MTRecipeMaps.oneStepCircuitPoolRecipes);
        for (WorkThread thread : getThreads()) {
            if (missingLock(thread.getRecipeMap())) return true;
        }
        return false;
    }

    private boolean missingLock(RecipeMap<?> map) {
        NanoScaleRecipeLock lock = lockFor(map);
        if (lock == null) return false;
        GTRecipe recipe = lock.resolve(map);
        return recipe == null || !recipe.mEnabled;
    }

    private void bindOnSettlement(RecipeMap<?> map, GTRecipe recipe) {
        if (!isRecipeLockingEnabled() || lockFor(map) != null) return;
        afterInputSettlement(() -> {
            recipeLocks.put(map.unlocalizedName, new NanoScaleRecipeLock(map, recipe));
            markDirty();
        });
    }

    @Override
    protected void setupProcessingLogic(ProcessingLogic logic) {
        super.setupProcessingLogic(logic);
        // Our lock selects a recipe, leaving the full GT matcher and debit path in charge of the actual inputs.
        // GT's single global cost snapshot cannot represent ten other workers or reload a fake page.
        logic.setRecipeLocking(this, false);
    }

    /**
     * Mode 1's recipe source. The pool holds <b>fake</b> recipes (NEI pages first; GT's lookup skips fakes on purpose -
     * indexing up to 54 item + 54 fluid inputs per page would bloat {@code GTRecipeLookup}), so mode 1 resolves the
     * page itself and feeds the shared pipeline as {@code MTAssFactory} does for Assembly Lines: parallels, overclock,
     * void protection, ME buses and consumption stay shared.
     * <p>
     * Only mode 1 takes this branch; mode 0 never uses the processing logic and its other maps are non-fake.
     */
    @Override
    protected ProcessingLogic createProcessingLogic() {
        return new MTProcessingLogic() {

            @Override
            protected @NotNull Stream<GTRecipe> findRecipeMatches(@Nullable RecipeMap<?> map) {
                if (machineMode != MODE_ONE_STEP_CIRCUIT_POOL) return super.findRecipeMatches(map);
                RecipeMap<?> pool = MTRecipeMaps.oneStepCircuitPoolRecipes;
                NanoScaleRecipeLock lock = lockFor(pool);
                Stream<GTRecipe> candidates = lock == null ? pool.getAllRecipes()
                    .stream() : Stream.ofNullable(lock.resolve(pool));
                return candidates.filter(recipe -> recipe.mEnabled)
                    .filter(recipe -> recipe.isRecipeInputEqual(false, false, inputFluids, inputItems));
            }

            @Override
            protected @NotNull CheckRecipeResult validateRecipe(@NotNull GTRecipe recipe) {
                if (machineMode == MODE_ONE_STEP_CIRCUIT_POOL) {
                    RecipeMap<?> pool = MTRecipeMaps.oneStepCircuitPoolRecipes;
                    NanoScaleRecipeLock lock = lockFor(pool);
                    if (!recipe.mEnabled || (lock != null && lock.resolve(pool) != recipe)
                        || !recipe.isRecipeInputEqual(false, false, matchingFluids(recipe, inputFluids), inputItems)) {
                        return CheckRecipeResultRegistry.NO_RECIPE;
                    }
                }
                return super.validateRecipe(recipe);
            }

            @Override
            protected @NotNull ParallelHelper createParallelHelper(@NotNull GTRecipe recipe) {
                // Only expose live stacks with the right tags, retaining all other inputs for later candidates.
                return super.createParallelHelper(recipe).setFluidInputs(matchingFluids(recipe, inputFluids));
            }

            @Override
            protected @NotNull CheckRecipeResult onRecipeStart(@NotNull GTRecipe recipe) {
                CheckRecipeResult result = super.onRecipeStart(recipe);
                if (result.wasSuccessful()) bindOnSettlement(MTRecipeMaps.oneStepCircuitPoolRecipes, recipe);
                return result;
            }

            @Override
            public CheckRecipeResult process() {
                setEuModifier(getEuModifier());
                setSpeedBonus(getSpeedBonus());
                setOverclock(isEnablePerfectOverclock() ? 4 : 2, 4);
                return super.process();
            }
        }.setMaxParallelSupplier(this::getTrueParallel);
    }

    @Override
    protected CheckRecipeResult doCheckRecipe() {
        if (machineMode != MODE_ONE_STEP_CIRCUIT_POOL) return super.doCheckRecipe();
        CheckRecipeResult result = CheckRecipeResultRegistry.NO_RECIPE;
        for (int circuit = 1; circuit <= 9; circuit++) {
            final int selector = circuit;
            CheckRecipeResult found = checkSources(
                circuit,
                (buses, buffers, color) -> processOneStepInputs(selector, buses, buffers, color));
            if (found.wasSuccessful()) return found;
            if (found != CheckRecipeResultRegistry.NO_RECIPE) result = found;
        }
        return result;
    }

    private CheckRecipeResult processOneStepInputs(int circuit, ArrayList<MTEHatchInputBus> buses,
        ArrayList<DualInputBinding> dualInputs, byte color) {
        ArrayList<ItemStack> items = getThreadItems(buses, dualInputs);
        ItemStack selector = GTUtility.getIntegratedCircuit(circuit);
        selector.stackSize = 0;
        items.add(selector);
        processingLogic.setInputItems(items);
        processingLogic
            .setInputFluids(getThreadFluidStacks(dualInputs, getThreadFluidHatches(Collections.singleton(color))));
        return processingLogic.process();
    }

    @Override
    protected int getMaxNewTasksPerThread(WorkThread thread) {
        // One independent recipe per thread; threads give cross-pool parallelism, and per-thread GUI/Waila progress
        // stays accurate.
        return 1;
    }

    @Override
    protected int getMaxParallelForThread(WorkThread thread) {
        // The panel limits each pool independently. All pools still share the remaining power budget.
        return getTrueParallel();
    }

    @Override
    protected CheckRecipeResult checkAndStartThread(IGregTechTileEntity base, WorkThread thread) {
        RecipeMap<?> recipeMap = thread.getRecipeMap();
        if (recipeMap == null || !mMachine) return CheckRecipeResultRegistry.NO_RECIPE;
        if (thread.isActive()) return CheckRecipeResultRegistry.NO_RECIPE;

        return checkSources(
            thread.getCircuitNumber(),
            (buses, buffers, color) -> tryStartThread(thread, buses, buffers, color));
    }

    @FunctionalInterface
    private interface SourceCheck {

        CheckRecipeResult check(ArrayList<MTEHatchInputBus> buses, ArrayList<DualInputBinding> buffers, byte color);
    }

    /** A selector identifies a recipe pool. Within it, GT treats each paint color as a separate input group. */
    private CheckRecipeResult checkSources(int circuit, SourceCheck check) {
        ArrayList<MTEHatchInputBus> buses = getThreadInputBuses(circuit);
        ArrayList<DualInputBinding> dualInputs = getThreadDualInputs(circuit);
        if (buses.isEmpty() && dualInputs.isEmpty()) return CheckRecipeResultRegistry.NO_RECIPE;

        Set<Byte> colors = new TreeSet<>(getThreadColors(buses, dualInputs));
        for (MTEHatchInput hatch : GTUtility.filterValidMTEs(mInputHatches)) {
            if (hatch.getColor() != -1) colors.add(hatch.getColor());
        }
        if (colors.isEmpty()) colors.add((byte) -1);

        CheckRecipeResult result = CheckRecipeResultRegistry.NO_RECIPE;
        for (DualInputBinding binding : dualInputs) {
            for (byte color : colors) {
                if (binding.color != -1 && binding.color != color) continue;
                CheckRecipeResult found = check
                    .check(new ArrayList<>(), new ArrayList<>(Collections.singletonList(binding)), color);
                if (found.wasSuccessful()) return found;
                if (found != CheckRecipeResultRegistry.NO_RECIPE) result = found;
            }
        }
        for (byte color : colors) {
            ArrayList<MTEHatchInputBus> group = new ArrayList<>();
            for (MTEHatchInputBus bus : buses) {
                if (bus.getColor() != -1 && bus.getColor() != color) continue;
                group.add(bus);
                if (!isInputSeparationEnabled()) continue;
                CheckRecipeResult found = check.check(group, new ArrayList<>(), color);
                if (found.wasSuccessful()) return found;
                if (found != CheckRecipeResultRegistry.NO_RECIPE) result = found;
                group.clear();
            }
            if (!group.isEmpty()) {
                CheckRecipeResult found = check.check(group, new ArrayList<>(), color);
                if (found.wasSuccessful()) return found;
                if (found != CheckRecipeResultRegistry.NO_RECIPE) result = found;
            }
        }
        return result;
    }

    private ArrayList<ItemStack> getThreadItems(ArrayList<MTEHatchInputBus> buses,
        ArrayList<DualInputBinding> dualInputs) {
        ArrayList<ItemStack> items = new ArrayList<>();
        for (MTEHatchInputBus bus : buses) {
            appendBusItems(items, bus);
        }
        for (DualInputBinding binding : dualInputs) {
            items.addAll(binding.items);
        }
        Set<ItemStack> seenItems = Collections.newSetFromMap(new IdentityHashMap<>());
        items.removeIf(stack -> stack.stackSize <= 0 || !seenItems.add(stack));
        return items;
    }

    private CheckRecipeResult tryStartThread(WorkThread thread, ArrayList<MTEHatchInputBus> buses,
        ArrayList<DualInputBinding> dualInputs, byte color) {
        RecipeMap<?> recipeMap = thread.getRecipeMap();
        ArrayList<ItemStack> items = getThreadItems(buses, dualInputs);

        ArrayList<FluidStack> fluidStacks = getThreadFluidStacks(
            dualInputs,
            getThreadFluidHatches(Collections.singleton(color)));
        if (items.isEmpty() && fluidStacks.isEmpty()) return CheckRecipeResultRegistry.NO_RECIPE;

        ItemStack[] itemInputs = items.toArray(new ItemStack[0]);
        FluidStack[] offered = fluidStacks.toArray(new FluidStack[0]);
        NanoScaleRecipeLock lock = lockFor(recipeMap);
        GTRecipe locked = lock == null ? null : lock.resolve(recipeMap);
        if (lock != null && locked == null) return CheckRecipeResultRegistry.NO_RECIPE;
        GTRecipe recipe = recipeMap.findRecipeQuery()
            .items(itemInputs)
            .fluids(offered)
            .filter(candidate -> {
                if (locked != null && candidate != locked) return false;
                if (thread.getCircuitNumber() == 4
                    && (getBoardTank(thread) == null || !getBoardTank(thread).canProcess(candidate))) return false;
                return candidate.isRecipeInputEqual(false, false, matchingFluids(candidate, offered), itemInputs);
            })
            .find();
        if (recipe == null) return CheckRecipeResultRegistry.NO_RECIPE;
        FluidStack[] fluidInputs = matchingFluids(recipe, offered);

        long recipeTier = thread.getCircuitNumber() == 2
            ? recipe.getMetadataOrDefault(NanochipAssemblyMatrixTierKey.INSTANCE, 1)
            : GTUtility.getTier(recipe.mEUt);
        if (getEnergyHatchTier() < recipeTier) {
            return CheckRecipeResultRegistry.insufficientMachineTier((int) recipeTier);
        }

        if (thread.getCircuitNumber() == 4) {
            BoardTankState tank = getBoardTank(thread);
            if (tank == null || !tank.canProcess(recipe)) {
                return CheckRecipeResultRegistry.NO_RECIPE;
            }
        }

        OpticalTaskData optical = thread.getCircuitNumber() == 9 ? createOpticalTaskData(fluidStacks) : null;
        if (thread.getCircuitNumber() == 9 && optical == null) return CheckRecipeResultRegistry.NO_RECIPE;
        if (thread.getCircuitNumber() == 8 && !hasFluid(fluidStacks, Materials.SuperCoolant.getFluid(1000))) {
            return CheckRecipeResultRegistry.NO_RECIPE;
        }

        long availableEUt = getMaxInputEu();
        long currentEUt = getTotalThreadEUt();
        if (currentEUt > availableEUt) {
            return CheckRecipeResultRegistry.insufficientPower(currentEUt);
        }

        long powerRoom = availableEUt - currentEUt;
        long[] overclocked = calculateOverclockedTask(thread, recipe, optical, powerRoom);
        long perUnitEUt = overclocked[0];
        int duration = (int) overclocked[1];
        int machineCap = getMaxParallelForThread(thread);
        double inputParallel = recipe.maxParallelCalculatedByInputs(machineCap, fluidInputs, itemInputs);
        long powerParallel = perUnitEUt == 0 ? machineCap : powerRoom / perUnitEUt;
        // Do not round a fractional inputParallel up to 1: the commit would run the task short of ingredients.
        int parallel = (int) Math.min(machineCap, Math.min(inputParallel, powerParallel));

        if (parallel <= 0 || powerParallel <= 0) {
            // If nothing else is running and even one copy cannot be powered, report insufficient power.
            if (currentEUt == 0 && inputParallel >= 1) {
                return CheckRecipeResultRegistry.insufficientPower(perUnitEUt);
            }
            return CheckRecipeResultRegistry.NO_RECIPE;
        }

        // Native GT matching and consumption share ore dictionary, NBT, catalysts, substitutes and long costs.
        if (!recipe.isRecipeInputEqual(false, false, parallel, fluidInputs, itemInputs)) {
            return CheckRecipeResultRegistry.NO_RECIPE;
        }
        ItemStack[] outputItems = calculateOutputItems(recipe, parallel);
        if (thread.getCircuitNumber() == 2) MTNACComponentItems.rollMatrixOutputs(outputItems);
        FluidStack[] outputFluids = calculateOutputFluids(recipe, parallel);
        recipe.consumeInput(parallel, fluidInputs, itemInputs);

        RecipeTask task = thread.start(duration, recipeMap, outputItems, outputFluids);
        bindOnSettlement(recipeMap, recipe);
        task.setEUt(perUnitEUt * parallel);
        task.setParallel(parallel);
        task.setInputColors(new byte[] { color });
        if (thread.getCircuitNumber() == 8 || thread.getCircuitNumber() == 9) {
            NanoScaleAuxiliary auxiliary = auxiliaryFor(optical);
            // checkSources admits just one dual buffer. Use the same live stacks as the initial match.
            if (!dualInputs.isEmpty()) auxiliary.reserve(dualInputs.get(0).fluids, duration);
            task.setModuleData(auxiliary);
        } else if (thread.getCircuitNumber() == 4) {
            int type = recipe.getMetadataOrDefault(BoardProcessingModuleFluidKey.INSTANCE, 1);
            task.setModuleData(new BoardTaskData(type, countOutputs(task)));
        }
        return CheckRecipeResultRegistry.SUCCESSFUL;
    }

    /** Reads the configured circuit first, then physical circuits when no configuration exists. */
    private static int getBusCircuitNumber(MTEHatchInputBus bus) {
        if (bus == null) return -1;
        int configuredSlot = bus instanceof MTEHatchInputBusCompressed ? 0 : bus.getCircuitSlot();
        if (configuredSlot >= 0 && configuredSlot < bus.mInventory.length) {
            ItemStack configured = bus.mInventory[configuredSlot];
            if (GTUtility.isAnyIntegratedCircuit(configured)) return configured.getItemDamage();
        }
        for (int slot = bus.getSizeInventory() - 1; slot >= 0; slot--) {
            ItemStack stack = bus.getStackInSlot(slot);
            if (GTUtility.isAnyIntegratedCircuit(stack)) return stack.getItemDamage();
        }
        return -1;
    }

    private void consumeAstralArrayFromBuses() {
        if (astralArrayUnlocked) return;
        ItemStack starArray = CustomItemList.astralArrayFabricator.get(1);
        for (ItemStack stack : getAllStoredInputs()) {
            if (stack != null && stack.stackSize > 0 && GTUtility.areStacksEqual(stack, starArray)) {
                stack.stackSize--;
                afterInputSettlement(() -> {
                    astralArrayUnlocked = true;
                    markDirty();
                });
                return;
            }
        }
    }

    /** The input buses bound to {@code circuit} by the circuit GT exposes for them. */
    private ArrayList<MTEHatchInputBus> getThreadInputBuses(int circuit) {
        if (busesByCircuit == null) {
            busesByCircuit = new HashMap<>();
            for (MTEHatchInputBus bus : GTUtility.filterValidMTEs(mInputBusses)) {
                if (bus == null || bus instanceof MTEHatchCraftingInputME) continue;
                int selector = getBusCircuitNumber(bus);
                if (selector > 0) busesByCircuit.computeIfAbsent(selector, ignored -> new ArrayList<>())
                    .add(bus);
            }
        }
        return busesByCircuit.computeIfAbsent(circuit, ignored -> new ArrayList<>());
    }

    /** One pattern buffer plus the live stacks the hatch handed out; decrementing them is the consumption. */
    private static final class DualInputBinding {

        private final List<FluidStack> fluids = new ArrayList<>();
        private final byte color;
        /** Live buffer stacks, not copies. */
        private final ArrayList<ItemStack> items;

        private DualInputBinding(IDualInputHatch hatch, IDualInputInventory inventory, ArrayList<ItemStack> items) {
            FluidStack[] stored = inventory.getFluidInputs();
            if (stored != null) {
                for (FluidStack fluid : stored) {
                    if (fluid != null && fluid.amount > 0) fluids.add(fluid);
                }
            }
            this.items = items;
            this.color = hatch instanceof MetaTileEntity mte ? mte.getColor() : -1;
        }
    }

    /** The programmable hatch buffers bound to {@code circuit} by the circuit they carry. */
    private ArrayList<DualInputBinding> getThreadDualInputs(int circuit) {
        if (buffersByCircuit == null) buffersByCircuit = indexDualInputs();
        return buffersByCircuit.computeIfAbsent(circuit, ignored -> new ArrayList<>());
    }

    private void appendBusItems(ArrayList<ItemStack> items, MTEHatchInputBus bus) {
        Map<GTUtility.ItemId, ItemStack> networkItems = null;
        if (bus instanceof MTEHatchInputBusME meBus) {
            try {
                networkItems = meItemSnapshots.computeIfAbsent(
                    meBus.getProxy()
                        .getGrid(),
                    ignored -> new HashMap<>());
            } catch (GridAccessException ignored) {
                // The real manual slot remains usable even when the network is unavailable.
            }
        }
        for (int i = bus.getSizeInventory() - 1; i >= 0; i--) {
            ItemStack stack = bus.getStackInSlot(i);
            if (stack == null || stack.stackSize <= 0 || GTUtility.isAnyIntegratedCircuit(stack)) continue;
            if (bus instanceof MTEHatchInputBusME meBus && stack != meBus.mInventory[meBus.getManualSlot()]) {
                if (networkItems == null) continue;
                GTUtility.ItemId id = GTUtility.ItemId.createNoCopy(stack);
                ItemStack canonical = networkItems.get(id);
                if (canonical == null) networkItems.put(id, stack);
                else stack = canonical;
            }
            if (stack != null && stack.stackSize > 0) items.add(stack);
        }
    }

    private Set<Byte> getThreadColors(ArrayList<MTEHatchInputBus> buses, ArrayList<DualInputBinding> dualInputs) {
        Set<Byte> colors = new HashSet<>();
        for (MTEHatchInputBus bus : buses) {
            byte color = bus.getColor();
            if (color != -1) colors.add(color);
        }
        for (DualInputBinding binding : dualInputs) {
            if (binding.color != -1) colors.add(binding.color);
        }
        return colors;
    }

    private ArrayList<MTEHatchInput> getThreadFluidHatches(ArrayList<MTEHatchInputBus> buses,
        ArrayList<DualInputBinding> dualInputs) {
        return getThreadFluidHatches(getThreadColors(buses, dualInputs));
    }

    private static byte[] toColorArray(Set<Byte> colors) {
        byte[] result = new byte[colors.size()];
        int index = 0;
        for (byte color : colors) result[index++] = color;
        return result;
    }

    private ArrayList<MTEHatchInput> getThreadFluidHatches(Set<Byte> colors) {
        ArrayList<MTEHatchInput> result = new ArrayList<>();
        for (MTEHatchInput hatch : GTUtility.filterValidMTEs(mInputHatches)) {
            byte hatchColor = hatch.getColor();
            if (colors.isEmpty() || hatchColor == -1 || colors.contains(hatchColor)) {
                result.add(hatch);
            }
        }
        return result;
    }

    private ArrayList<FluidStack> getThreadFluidStacks(ArrayList<MTEHatchInputBus> buses,
        ArrayList<DualInputBinding> dualInputs) {
        return getThreadFluidStacks(dualInputs, getThreadFluidHatches(buses, dualInputs));
    }

    private ArrayList<FluidStack> getThreadFluidStacks(ArrayList<DualInputBinding> dualInputs,
        List<MTEHatchInput> hatches) {
        ArrayList<FluidStack> fluids = new ArrayList<>();
        for (MTEHatchInput hatch : hatches) {
            if (hatch instanceof MTEHatchInputME meHatch) {
                Map<GTUtility.FluidId, FluidStack> networkFluids;
                try {
                    networkFluids = meFluidSnapshots.computeIfAbsent(
                        meHatch.getProxy()
                            .getGrid(),
                        ignored -> new HashMap<>());
                } catch (GridAccessException ignored) {
                    continue;
                }
                for (FluidStack fluid : meHatch.getStoredFluids()) {
                    if (fluid != null) {
                        GTUtility.FluidId id = GTUtility.FluidId.createNoCopy(fluid.getFluid(), null, fluid.tag);
                        fluids.add(networkFluids.computeIfAbsent(id, ignored -> fluid));
                    }
                }
            } else if (hatch instanceof MTEHatchMultiInput multiInput) {
                fluids.addAll(Arrays.asList(multiInput.getStoredFluid()));
            } else if (hatch instanceof MTEHatchInputDebug debugHatch) {
                for (FluidStack fluid : debugHatch.getFluidList()) {
                    if (fluid != null) fluids.add(new FluidStack(fluid, Integer.MAX_VALUE));
                }
            } else {
                fluids.add(hatch.getFillableStack());
            }
        }
        for (DualInputBinding binding : dualInputs) fluids.addAll(binding.fluids);
        Set<FluidStack> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        fluids.removeIf(fluid -> fluid == null || fluid.amount <= 0 || !seen.add(fluid));
        return fluids;
    }

    /**
     * GT counts by Fluid, but its actual debit uses FluidStack.isFluidEqual (including NBT). Expose only live
     * stacks that the recipe can debit. A recipe requiring two tags of the same fluid cannot safely use GT's
     * pooled counter or its recipe lock, so reject that ambiguous combination.
     */
    private static FluidStack[] matchingFluids(GTRecipe recipe, FluidStack[] offered) {
        if (recipe.mFluidInputs.length == 0) return new FluidStack[0];
        Map<Fluid, FluidStack> costs = new IdentityHashMap<>();
        for (int i = 0; i < recipe.mFluidInputs.length; i++) {
            FluidStack[] alternatives = recipe.mAltFluidInputs != null && i < recipe.mAltFluidInputs.length
                ? recipe.mAltFluidInputs[i]
                : null;
            if (alternatives == null) alternatives = new FluidStack[] { recipe.mFluidInputs[i] };
            for (FluidStack cost : alternatives) {
                if (cost == null || cost.amount <= 0) continue;
                FluidStack previous = costs.put(cost.getFluid(), cost);
                if (previous != null && !previous.isFluidEqual(cost)) return new FluidStack[0];
            }
        }
        ArrayList<FluidStack> matched = new ArrayList<>();
        for (FluidStack stack : offered) {
            if (stack != null && stack.isFluidEqual(costs.get(stack.getFluid()))) matched.add(stack);
        }
        return matched.toArray(new FluidStack[0]);
    }

    /** Valid programmable hatches; {@code GTUtility.filterValidMTEs} cannot take them (not MetaTileEntity). */
    private ArrayList<IDualInputHatch> validDualInputHatches() {
        ArrayList<IDualInputHatch> valid = new ArrayList<>();
        for (IDualInputHatch hatch : mDualInputHatches) {
            if (hatch == null) continue;
            if (hatch instanceof MetaTileEntity mte && !mte.isValid()) continue;
            valid.add(hatch);
        }
        return valid;
    }

    /** The shared ghost circuit is the only hatch-wide fallback. Other patterns have independent selectors. */
    private static int getDualHatchCircuitNumber(ItemStack[] shared) {
        if (shared != null) {
            for (ItemStack stack : shared) {
                if (GTUtility.isAnyIntegratedCircuit(stack)) return stack.getItemDamage();
            }
        }
        return -1;
    }

    private static int getDualInventoryCircuitNumber(ItemStack[] inputs) {
        if (inputs == null) return -1;
        for (ItemStack stack : inputs) {
            if (stack != null && stack.stackSize <= 0 && GTUtility.isAnyIntegratedCircuit(stack)) {
                return stack.getItemDamage();
            }
        }
        for (ItemStack stack : inputs) {
            if (GTUtility.isAnyIntegratedCircuit(stack)) return stack.getItemDamage();
        }
        return -1;
    }

    /** Classify each live buffer once per settlement window, including buffers containing only fluids. */
    private Map<Integer, ArrayList<DualInputBinding>> indexDualInputs() {
        Map<Integer, ArrayList<DualInputBinding>> result = new HashMap<>();
        for (IDualInputHatch hatch : validDualInputHatches()) {
            ItemStack[] shared = hatch.getSharedItems();
            int hatchCircuit = getDualHatchCircuitNumber(shared);
            for (Iterator<? extends IDualInputInventory> it = hatch.inventories(); it.hasNext();) {
                IDualInputInventory inventory = it.next();
                if (inventory == null) continue;
                ItemStack[] inputs = inventory.getItemInputs();
                int inventoryCircuit = getDualInventoryCircuitNumber(inputs);
                int selector = inventoryCircuit >= 0 ? inventoryCircuit : hatchCircuit;
                if (selector <= 0 || selector > getMaxThreadCount()) continue;
                ArrayList<ItemStack> items = new ArrayList<>();
                appendDualItems(items, inputs);
                appendDualItems(items, shared);
                result.computeIfAbsent(selector, ignored -> new ArrayList<>())
                    .add(new DualInputBinding(hatch, inventory, items));
            }
        }
        return result;
    }

    private static void appendDualItems(List<ItemStack> items, ItemStack[] inputs) {
        if (inputs == null) return;
        for (ItemStack stack : inputs) {
            if (stack != null && stack.stackSize > 0 && !GTUtility.isAnyIntegratedCircuit(stack)) items.add(stack);
        }
    }

    /** Bound Board sources, or unpainted fluid hatches while no Board item source is currently available. */
    private ArrayList<FluidStack> getBoardFluidStacks(WorkThread thread) {
        ArrayList<MTEHatchInputBus> buses = getThreadInputBuses(thread.getCircuitNumber());
        ArrayList<DualInputBinding> dualInputs = getThreadDualInputs(thread.getCircuitNumber());
        if (buses.isEmpty() && dualInputs.isEmpty()) {
            for (RecipeTask task : thread.getTasks()) {
                if (task.getInputColors() != null) {
                    Set<Byte> colors = new HashSet<>();
                    for (byte color : task.getInputColors()) colors.add(color);
                    return getThreadFluidStacks(dualInputs, getThreadFluidHatches(colors));
                }
            }
            ArrayList<MTEHatchInput> commonHatches = getThreadFluidHatches(buses, dualInputs);
            commonHatches.removeIf(hatch -> hatch.getColor() != -1);
            return getThreadFluidStacks(dualInputs, commonHatches);
        }
        return getThreadFluidStacks(buses, dualInputs);
    }

    private float getThreadEuModifier(WorkThread thread, GTRecipe recipe, OpticalTaskData optical) {
        return switch (thread.getCircuitNumber()) {
            case 5 -> getEtchingEuModifier();
            case 9 -> optical.euModifier;
            default -> 1.0F;
        };
    }

    private BoardTankState getBoardTank(WorkThread thread) {
        return thread == null ? null : boardTanks.get(thread.getName());
    }

    /**
     * Immersion fluids the Board Processor accepts, in GT5U's {@code BoardProcessingModuleFluidKey} order
     * ({@code MTEBoardProcessorModule#LEGAL_FLUIDS}; UU-Matter is type 5 since 5.09.54.183). One tank per type, so any
     * of them can be fed without swapping what is inside.
     */
    private static final Materials[] BOARD_TANK_FLUIDS = { Materials.IronIIIChloride, Materials.GrowthMediumSterilized,
        Materials.BioMediumSterilized, Materials.PrismaticAcid, Materials.UUMatter };

    public int getBoardTankTypeCount() {
        return BOARD_TANK_FLUIDS.length;
    }

    /** The immersion fluid a tank of {@code type} takes, or null for a type that does not exist. */
    private static FluidStack boardTankFluid(int type) {
        return type >= 1 && type <= BOARD_TANK_FLUIDS.length ? BOARD_TANK_FLUIDS[type - 1].getFluid(0) : null;
    }

    /** The impurity the fluid of {@code type} turns into (GT5U: {@code MTEBoardProcessorModule#fillTank}). */
    private static FluidStack boardTankImpurity(int type) {
        return switch (type) {
            case 1 -> GGMaterial.ferrousChloride.getFluidOrGas(0);
            case 2 -> Materials.GrowthMediumRaw.getFluid(0);
            case 3 -> Materials.BioMediumRaw.getFluid(0);
            case 4 -> Materials.PrismaticGas.getFluid(0);
            case 5 -> Materials.UUAmplifier.getFluid(0);
            default -> null;
        };
    }

    public FluidStack getBoardTankStoredFluid(int type) {
        BoardTankState tank = getBoardTank(getThread("BoardProcessor"));
        BoardTank chamber = tank == null ? null : tank.getTank(type);
        return chamber == null || chamber.storedFluid == null ? null : chamber.storedFluid.copy();
    }

    public FluidStack getBoardTankImpurityFluid(int type) {
        BoardTankState tank = getBoardTank(getThread("BoardProcessor"));
        BoardTank chamber = tank == null ? null : tank.getTank(type);
        return chamber == null || chamber.impurityFluid == null ? null : chamber.impurityFluid.copy();
    }

    public int getBoardTankFluidAmount(int type) {
        BoardTankState tank = getBoardTank(getThread("BoardProcessor"));
        BoardTank chamber = tank == null ? null : tank.getTank(type);
        return chamber == null ? 0 : chamber.fluidAmount;
    }

    public int getBoardTankCapacity() {
        return BoardTankState.CAPACITY;
    }

    public double getBoardTankImpurityPercentage(int type) {
        BoardTankState tank = getBoardTank(getThread("BoardProcessor"));
        BoardTank chamber = tank == null ? null : tank.getTank(type);
        return chamber == null ? 0 : chamber.getImpurityPercentage();
    }

    public FluidStack getBoardTankRequiredFluid(int type) {
        return boardTankFluid(type);
    }

    public int getBoardAutoFlushPercentage() {
        BoardTankState state = getBoardTank(getThread("BoardProcessor"));
        return state == null ? 100 : state.autoFlushPercentage;
    }

    public void setBoardAutoFlushPercentage(int percentage) {
        if (getBaseMetaTileEntity() == null || !getBaseMetaTileEntity().isServerSide()) return;
        BoardTankState state = getBoardTank(getThread("BoardProcessor"));
        if (state != null) {
            state.autoFlushPercentage = Math.max(1, Math.min(100, percentage));
            markDirty();
        }
    }

    /** Queued until the Board task has finished, so its output cannot pollute a replacement bath. */
    public void requestBoardTankFlush(int type) {
        if (getBaseMetaTileEntity() == null || !getBaseMetaTileEntity().isServerSide()) return;
        BoardTankState state = getBoardTank(getThread("BoardProcessor"));
        BoardTank tank = state == null ? null : state.getTank(type);
        if (tank != null && tank.fluidAmount > 0) {
            tank.flushRequested = true;
            markDirty();
        }
    }

    /** 0 empty, 1 below start level, 2 ready, 3 queued flush, 4 waiting for output space. */
    public int getBoardTankStatus(int type) {
        BoardTankState state = getBoardTank(getThread("BoardProcessor"));
        BoardTank tank = state == null ? null : state.getTank(type);
        if (tank == null || tank.fluidAmount <= 0) return 0;
        if (tank.pendingFlush != null) return 4;
        if (tank.flushRequested || tank.getImpurityPercentage() >= getBoardAutoFlushPercentage() / 100.0) return 3;
        return tank.canProcess() ? 2 : 1;
    }

    public boolean isThreadAwaitingOutput(int index) {
        WorkThread thread = getThreadByIndex(index);
        return thread != null && thread.getTasks()
            .stream()
            .anyMatch(RecipeTask::isAwaitingOutput);
    }

    private float getBoardDurationModifier(WorkThread thread, GTRecipe recipe) {
        BoardTankState tank = getBoardTank(thread);
        return tank == null ? 1.0F : tank.getDurationMultiplier(recipe);
    }

    private float getThreadSpeedModifier(WorkThread thread, GTRecipe recipe, OpticalTaskData optical) {
        return switch (thread.getCircuitNumber()) {
            case 4 -> getBoardDurationModifier(thread, recipe);
            case 5 -> getEtchingSpeedModifier();
            case 9 -> optical.speedModifier;
            default -> 1.0F;
        };
    }

    private float getEtchingEuModifier() {
        long amps = getMaxInputAmps();
        long divisor = Math.max(1, GTUtility.log4ceil(amps) - 3);
        return 1.0F / divisor;
    }

    private float getEtchingSpeedModifier() {
        long tier = getEnergyHatchTier();
        return 1.0F / Math.max(1, tier - 9);
    }

    private static final Materials[] OPTICAL_WATERS = { Materials.Grade3PurifiedWater, Materials.Grade4PurifiedWater,
        Materials.Grade5PurifiedWater, Materials.Grade6PurifiedWater, Materials.Grade7PurifiedWater,
        Materials.Grade8PurifiedWater };
    private static final int[] OPTICAL_WATER_AMOUNTS = { 1000, 800, 800, 600, 600, 400 };

    private static boolean hasFluid(List<FluidStack> inputs, FluidStack request) {
        long available = 0;
        for (FluidStack input : inputs) {
            if (input != null && input.isFluidEqual(request)) available += input.amount;
        }
        return available >= request.amount;
    }

    private OpticalTaskData createOpticalTaskData(ArrayList<FluidStack> fluids) {
        ArrayList<FluidStack> waters = new ArrayList<>();
        for (int i = 0; i < OPTICAL_WATERS.length; i++) {
            FluidStack water = OPTICAL_WATERS[i].getFluid(OPTICAL_WATER_AMOUNTS[i]);
            if (hasFluid(fluids, water)) waters.add(water);
            if (waters.size() == 2) return new OpticalTaskData(waters.get(0), waters.get(1));
        }
        return null;
    }

    private long[] calculateOverclockedTask(WorkThread thread, GTRecipe recipe, OpticalTaskData optical,
        long powerRoom) {
        double duration = recipe.mDuration * getSpeedBonus() * getThreadSpeedModifier(thread, recipe, optical);
        double eut = recipe.mEUt * getEuModifier() * getThreadEuModifier(thread, recipe, optical);
        long recipeTier = thread.getCircuitNumber() == 2
            ? recipe.getMetadataOrDefault(NanochipAssemblyMatrixTierKey.INSTANCE, 1)
            : GTUtility.getTier(recipe.mEUt);
        int maxOverclocks = (int) Math.max(0, getEnergyHatchTier() - recipeTier);
        for (int i = 0; i < maxOverclocks; i++) {
            if (duration / 2.0 < 100 || eut * 2.0 > powerRoom) break;
            duration /= 2.0;
            eut *= 2.0;
        }
        return new long[] { Math.max(0, (long) Math.ceil(eut)),
            Math.max(1, Math.min(Integer.MAX_VALUE, (long) Math.ceil(duration))) };
    }

    private static ItemStack[] calculateOutputItems(GTRecipe recipe, int parallel) {
        ArrayList<ItemStack> outputs = new ArrayList<>();
        for (int i = 0; i < recipe.mOutputs.length; i++) {
            ItemStack output = recipe.mOutputs[i];
            if (output == null) continue;
            long multiplier = ParallelHelper
                .calculateIntegralChancedOutputMultiplier(recipe.getOutputChance(i), parallel);
            ParallelHelper.addItemsLong(outputs, output, (long) output.stackSize * multiplier);
        }
        return outputs.toArray(new ItemStack[0]);
    }

    private static FluidStack[] calculateOutputFluids(GTRecipe recipe, int parallel) {
        ArrayList<FluidStack> outputs = new ArrayList<>();
        for (int i = 0; i < recipe.mFluidOutputs.length; i++) {
            FluidStack output = recipe.mFluidOutputs[i];
            if (output == null) continue;
            long multiplier = ParallelHelper
                .calculateIntegralChancedOutputMultiplier(recipe.getFluidOutputChance(i), parallel);
            ParallelHelper.addFluidsLong(outputs, output, (long) output.amount * multiplier);
        }
        return outputs.toArray(new FluidStack[0]);
    }

    public int getThreadProgressTime(int index) {
        WorkThread thread = getThreadByIndex(index);
        return thread == null ? 0 : thread.getProgressTime();
    }

    public int getThreadMaxProgressTime(int index) {
        WorkThread thread = getThreadByIndex(index);
        return thread == null ? 0 : thread.getMaxProgressTime();
    }

    public int getThreadParallel(int index) {
        WorkThread thread = getThreadByIndex(index);
        return thread == null ? 0 : thread.getParallel();
    }

    public long getThreadEUt(int index) {
        WorkThread thread = getThreadByIndex(index);
        return thread == null ? 0 : thread.getEUt();
    }

    public String getThreadOutputText(int index) {
        WorkThread thread = getThreadByIndex(index);
        if (thread == null || !thread.isActive()
            || thread.getTasks()
                .isEmpty())
            return "";
        ItemStack[] outputs = thread.getTasks()
            .get(0)
            .getOutputItems();
        if (outputs == null || outputs.length == 0) return "";
        StringBuilder sb = new StringBuilder();
        for (ItemStack output : outputs) {
            if (output == null || output.stackSize <= 0) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append("  ")
                .append(output.getDisplayName())
                .append(" x ")
                .append(output.stackSize);
        }
        return sb.toString();
    }

    public String getThreadStatusText() {
        StringBuilder sb = new StringBuilder();
        for (WorkThread thread : getThreads()) {
            if (!thread.isActive()) continue;
            sb.append(EnumChatFormatting.AQUA)
                .append(thread.getName())
                .append(EnumChatFormatting.RESET)
                .append(": ");
            if (thread.getCircuitNumber() == 4) {
                BoardTankState tank = getBoardTank(thread);
                if (tank != null) {
                    sb.append("Tanks ");
                    for (int type = 1; type <= getBoardTankTypeCount(); type++) {
                        BoardTank chamber = tank.getTank(type);
                        if (chamber != null && chamber.fluidAmount > 0) {
                            sb.append(type)
                                .append(':')
                                .append(chamber.fluidAmount)
                                .append('/')
                                .append(BoardTankState.CAPACITY)
                                .append(' ');
                        }
                    }
                }
            }
            for (RecipeTask task : thread.getTasks()) {
                sb.append(task.getProgressTime())
                    .append('/')
                    .append(task.getMaxProgressTime())
                    .append("t ")
                    .append(task.getParallel())
                    .append("x ")
                    .append(task.getEUt())
                    .append("EU/t  ");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static NanoScaleAuxiliary auxiliaryFor(@Nullable OpticalTaskData optical) {
        return optical == null
            ? new NanoScaleAuxiliary(Collections.singletonList(Materials.SuperCoolant.getFluid(1000)), 1.0F)
            : new NanoScaleAuxiliary(optical.waters, optical.waterDiscount);
    }

    @Override
    protected boolean onTaskTick(WorkThread thread, RecipeTask task) {
        if (task.getProgressTime() % 20 != 0) return true;
        if (thread.getCircuitNumber() != 8 && thread.getCircuitNumber() != 9) return true;
        NanoScaleAuxiliary auxiliary = (NanoScaleAuxiliary) task.getModuleData();
        List<FluidStack> requests = auxiliary == null ? null : auxiliary.due();
        if (requests != null && requests.isEmpty()) {
            auxiliary.paid();
            return true;
        }

        startRecipeProcessing();
        try {
            if (task.getInputColors() == null) {
                // Very old saves lack a color. Infer it once, without borrowing another pattern's fluids.
                int circuit = thread.getCircuitNumber();
                Set<Byte> inferred = getThreadColors(getThreadInputBuses(circuit), getThreadDualInputs(circuit));
                task.setInputColors(toColorArray(inferred));
            }
            Set<Byte> colors = new HashSet<>();
            for (byte color : task.getInputColors()) colors.add(color);
            if (colors.isEmpty()) colors.add((byte) -1);
            ArrayList<FluidStack> inputs = getThreadFluidStacks(
                new ArrayList<DualInputBinding>(),
                getThreadFluidHatches(colors));
            if (auxiliary == null) {
                // Older Optical tasks may have no saved water pair. Select it from the external supply once.
                OpticalTaskData restored = createOpticalTaskData(inputs);
                if (restored == null) {
                    stopMachine(ShutDownReasonRegistry.outOfFluid(OPTICAL_WATERS[0].getFluid(1000)));
                    return false;
                }
                auxiliary = auxiliaryFor(restored);
                task.setModuleData(auxiliary);
                requests = auxiliary.due();
            }
            // Validate both waters before touching either external balance.
            for (FluidStack request : requests) {
                if (!hasFluid(inputs, request)) {
                    stopMachine(ShutDownReasonRegistry.outOfFluid(request));
                    return false;
                }
            }
            for (FluidStack request : requests) {
                int remaining = request.amount;
                for (FluidStack input : inputs) {
                    if (!input.isFluidEqual(request)) continue;
                    int taken = Math.min(input.amount, remaining);
                    input.amount -= taken;
                    remaining -= taken;
                    if (remaining == 0) break;
                }
            }
        } finally {
            endRecipeProcessing();
        }
        if (!wasLastInputSettlementSuccessful() || !getBaseMetaTileEntity().isAllowedToWork()) return false;
        auxiliary.paid();
        return true;
    }

    @Override
    protected void writeTaskData(WorkThread thread, RecipeTask task, NBTTagCompound entry) {
        if (task.getModuleData() instanceof BoardTaskData board) {
            entry.setInteger("boardType", board.type);
            entry.setLong("producedItems", board.producedItems);
        }
        if (task.getModuleData() instanceof NanoScaleAuxiliary auxiliary) auxiliary.save(entry);
    }

    @Override
    protected void readTaskData(WorkThread thread, RecipeTask task, NBTTagCompound entry) {
        if (thread.getCircuitNumber() == 4) {
            int type = entry.hasKey("boardType") ? entry.getInteger("boardType") : getSavedBoardType(task);
            long produced = entry.hasKey("producedItems") ? entry.getLong("producedItems") : countOutputs(task);
            task.setModuleData(new BoardTaskData(type, produced));
        }
        if (thread.getCircuitNumber() != 8 && thread.getCircuitNumber() != 9) return;
        OpticalTaskData optical = null;
        if (thread.getCircuitNumber() == 9) {
            NBTTagList waters = entry.getTagList("opticalWaters", 10);
            if (waters.tagCount() != 2) return;
            FluidStack first = FluidStack.loadFluidStackFromNBT(waters.getCompoundTagAt(0));
            FluidStack second = FluidStack.loadFluidStackFromNBT(waters.getCompoundTagAt(1));
            if (first == null || second == null || first.isFluidEqual(second)) return;
            optical = new OpticalTaskData(first, second);
        }
        NanoScaleAuxiliary auxiliary = auxiliaryFor(optical);
        auxiliary.load(entry, task.getMaxProgressTime(), task.getProgressTime());
        task.setModuleData(auxiliary);
    }

    private record BoardTaskData(int type, long producedItems) {}

    private long countOutputs(RecipeTask task) {
        long count = 0;
        if (task.getOutputItems() != null) {
            for (ItemStack stack : task.getOutputItems()) {
                if (stack != null && stack.stackSize > 0) count += stack.stackSize;
            }
        }
        return count;
    }

    private int getSavedBoardType(RecipeTask task) {
        ItemStack[] outputs = task.getOutputItems();
        if (outputs != null && outputs.length > 0) {
            for (GTRecipe recipe : MTRecipeMaps.nanoScaleFoundryBoardProcessorRecipes.getAllRecipes()) {
                if (recipe.mOutputs.length > 0 && GTUtility.areStacksEqual(outputs[0], recipe.mOutputs[0], true)) {
                    return recipe.getMetadataOrDefault(BoardProcessingModuleFluidKey.INSTANCE, 1);
                }
            }
        }
        return 1;
    }

    /** Large batches may exceed the entire bus capacity. The protected transactions in finishTask take what fits. */
    @Override
    protected boolean canOutputTask(RecipeTask task) {
        return true;
    }

    /** Eject what fits, retaining the already rolled remainder across retries and chunk reloads. */
    @Override
    protected boolean finishTask(WorkThread thread, RecipeTask task) {
        boolean complete = true;
        if (task.getOutputItems() != null && task.getOutputItems().length > 0) {
            ItemEjectionHelper items = new ItemEjectionHelper(getOutputBusses(), true);
            complete = NanoScaleOutput
                .deliver(task.getOutputItems(), stack -> stack.stackSize, items::ejectStack, () -> {
                    items.commit();
                    markDirty();
                });
        }
        if (task.getOutputFluids() != null && task.getOutputFluids().length > 0) {
            FluidEjectionHelper fluids = new FluidEjectionHelper(getOutputHatches(task.getOutputFluids()), true);
            complete &= NanoScaleOutput
                .deliver(task.getOutputFluids(), stack -> stack.amount, fluids::ejectStack, () -> {
                    fluids.commit();
                    markDirty();
                });
        }
        if (!complete) return false;
        onTaskFinished(thread, task);
        return true;
    }

    @Override
    protected void onTaskFinished(WorkThread thread, RecipeTask task) {
        if (thread.getCircuitNumber() == 4) {
            BoardTankState tank = getBoardTank(thread);
            if (tank != null && task.getModuleData() instanceof BoardTaskData board) {
                tank.addProcessed(board.type, board.producedItems);
            }
        }
    }

    @Override
    public void saveNBTData(NBTTagCompound aNBT) {
        super.saveNBTData(aNBT);
        aNBT.removeTag("mSingleRecipeCheck");
        NBTTagList locks = new NBTTagList();
        if (isRecipeLockingEnabled()) {
            for (NanoScaleRecipeLock lock : recipeLocks.values()) locks.appendTag(lock.save());
        }
        aNBT.setTag("nsfRecipeLocks", locks);
        aNBT.setBoolean("nsfAstralArray", astralArrayUnlocked);
        NBTTagList tankList = new NBTTagList();
        for (Map.Entry<String, BoardTankState> entry : boardTanks.entrySet()) {
            NBTTagCompound tankTag = new NBTTagCompound();
            tankTag.setString("thread", entry.getKey());
            entry.getValue()
                .writeToNBT(tankTag);
            tankList.appendTag(tankTag);
        }
        aNBT.setTag("nsfBoardTanks", tankList);
    }

    @Override
    public void loadNBTData(NBTTagCompound aNBT) {
        // Old one-step locks need to be removed from GT's normal lookup before it can disable the machine.
        NBTTagCompound legacy = aNBT.getCompoundTag("mSingleRecipeCheck");
        if (!legacy.hasNoTags()) {
            aNBT = (NBTTagCompound) aNBT.copy();
            aNBT.removeTag("mSingleRecipeCheck");
        }
        super.loadNBTData(aNBT);
        recipeLocks.clear();
        if (isRecipeLockingEnabled()) {
            if (!legacy.hasNoTags()) {
                String name = MTRecipeMaps.oneStepCircuitPoolRecipes.unlocalizedName;
                NBTTagCompound old = (NBTTagCompound) legacy.copy();
                if (!old.hasKey("recipemap")) old.setString("recipemap", name);
                recipeLocks.put(name, new NanoScaleRecipeLock(old));
            }
            NBTTagList locks = aNBT.getTagList("nsfRecipeLocks", 10);
            for (int i = 0; i < locks.tagCount(); i++) {
                NBTTagCompound saved = locks.getCompoundTagAt(i);
                recipeLocks.put(saved.getString("recipemap"), new NanoScaleRecipeLock(saved));
            }
        }
        astralArrayUnlocked = aNBT.getBoolean("nsfAstralArray");
        // The base class restores machineMode; a save without the array cannot be in mode 1.
        if (!astralArrayUnlocked) {
            machineMode = MODE_THREADS;
        }

        boardTanks.clear();
        boardTanks.put("BoardProcessor", new BoardTankState());
        if (!aNBT.hasKey("nsfBoardTanks")) return;
        NBTTagList tankList = aNBT.getTagList("nsfBoardTanks", 10);
        for (int i = 0; i < tankList.tagCount(); i++) {
            NBTTagCompound tankTag = tankList.getCompoundTagAt(i);
            BoardTankState tank = new BoardTankState();
            tank.readFromNBT(tankTag);
            boardTanks.put(tankTag.getString("thread"), tank);
        }
    }

    @Override
    public void setItemNBT(NBTTagCompound NBT) {
        if (astralArrayUnlocked) {
            NBT.setBoolean("nsfAstralArray", true);
        }
    }

    @Override
    public void addAdditionalTooltipInformation(ItemStack stack, List<String> tooltip) {
        if (stack.hasTagCompound() && stack.getTagCompound()
            .getBoolean("nsfAstralArray")) {
            tooltip.add(
                EnumChatFormatting.DARK_PURPLE + StatCollector.translateToLocal("machine.nanoscale.tooltip.astral"));
        }
    }

    private void tickBoardTanks() {
        for (WorkThread thread : getThreads()) {
            if (thread.getCircuitNumber() != 4) continue;
            BoardTankState tank = getBoardTank(thread);
            if (tank == null) continue;
            tank.tick(this, thread);
        }
    }

    @Override
    public void onPostTick(IGregTechTileEntity base, long tick) {
        if (base.isServerSide() && base.isAllowedToWork()
            && tick % 20 == 0
            && machineMode == MODE_THREADS
            && mMachine) {
            tickBoardTanks();
        }
        super.onPostTick(base, tick);
    }

    @Override
    protected boolean usesThreadedProcessing() {
        return machineMode != MODE_ONE_STEP_CIRCUIT_POOL;
    }

    @Override
    public void getWailaNBTData(EntityPlayerMP player, TileEntity tile, NBTTagCompound tag, World world, int x, int y,
        int z) {
        super.getWailaNBTData(player, tile, tag, world, x, y, z);
        if (hasMissingRecipeLock()) tag.setBoolean("nsfMissingLock", true);
        if (machineMode != MODE_ONE_STEP_CIRCUIT_POOL) return;
        RecipeMap<?> pool = MTRecipeMaps.oneStepCircuitPoolRecipes;
        NanoScaleRecipeLock lock = lockFor(pool);
        GTRecipe recipe = lock == null ? null : lock.resolve(pool);
        if (recipe != null)
            tag.setString("lockedRecipeName", SingleRecipeCheck.getDisplayString(recipe, false, true, false, true));
    }

    @Override
    protected String getWailaThreadName(String name) {
        return getLocalizedThreadName(name);
    }

    @Override
    protected void writeWailaThreadDetails(WorkThread thread, NBTTagCompound entry) {
        if (thread.getCircuitNumber() != 4) return;
        BoardTankState tank = getBoardTank(thread);
        entry.setBoolean("board", true);
        entry.setInteger("boardTankCount", getBoardTankTypeCount());
        for (int type = 1; type <= getBoardTankTypeCount(); type++) {
            BoardTank chamber = tank == null ? null : tank.getTank(type);
            entry.setInteger("tankFluid" + type, chamber == null ? 0 : chamber.fluidAmount);
            entry.setInteger(
                "tankImpurity" + type,
                chamber == null ? 0 : (int) Math.round(chamber.getImpurityPercentage() * 100));
            if (chamber != null && chamber.storedFluid != null) {
                entry.setString(
                    "tankFluidName" + type,
                    chamber.storedFluid.getFluid()
                        .getName());
                entry.setString(
                    "tankFluidIcon" + type,
                    TTRenderStack.create(GTUtility.getFluidDisplayStack(chamber.storedFluid, false), true));
            }
        }
    }

    @Override
    protected void addWailaThreadDetails(NBTTagCompound entry, List<String> currentTip) {
        if (entry.getBoolean("board")) addBoardTankTip(entry, currentTip);
    }

    @Override
    public void getExtraWailaBody(ItemStack itemStack, List<String> currentTip, NBTTagCompound tag,
        IWailaDataAccessor accessor, IWailaConfigHandler config) {
        super.getExtraWailaBody(itemStack, currentTip, tag, accessor, config);
        if (tag.getBoolean("nsfMissingLock")) {
            currentTip.add(StatCollector.translateToLocal("machine.nanoscale.status.missing_lock"));
        }
        if (tag.hasKey("machineMode") && tag.getInteger("machineMode") == MODE_ONE_STEP_CIRCUIT_POOL
            && tag.getBoolean("isActive")
            && !tag.getBoolean("incompleteStructure")) {
            currentTip.add(
                EnumChatFormatting.GOLD + StatCollector.translateToLocal("machine.nanoscale.status.mainthread")
                    + EnumChatFormatting.RESET);
        }
    }

    private void addBoardTankTip(NBTTagCompound entry, List<String> currentTip) {
        String immersionLabel = StatCollector
            .translateToLocal("GT5U.tooltip.nac.module.boardprocessor.immersion_fluid");
        String impurityLabel = StatCollector.translateToLocal("GT5U.tooltip.nac.module.boardprocessor.impurity");
        String emptyLabel = StatCollector.translateToLocal("GT5U.tooltip.nac.module.boardprocessor.empty");

        int count = entry.hasKey("boardTankCount") ? entry.getInteger("boardTankCount") : BOARD_TANK_FLUIDS.length;
        boolean any = false;
        for (int type = 1; type <= count; type++) {
            int amount = entry.getInteger("tankFluid" + type);
            if (amount <= 0) continue;
            if (!any) currentTip.add(EnumChatFormatting.GRAY + immersionLabel + EnumChatFormatting.RESET);
            any = true;
            StringBuilder line = new StringBuilder("  ");
            if (entry.hasKey("tankFluidIcon" + type)) {
                line.append(entry.getString("tankFluidIcon" + type));
            }
            if (entry.hasKey("tankFluidName" + type)) {
                String internalName = entry.getString("tankFluidName" + type);
                net.minecraftforge.fluids.Fluid fluid = FluidRegistry.getFluid(internalName);
                String displayName = fluid != null ? new FluidStack(fluid, 1).getLocalizedName() : internalName;
                line.append(EnumChatFormatting.AQUA)
                    .append(displayName)
                    .append(EnumChatFormatting.RESET);
            }
            line.append(SpecialChars.TAB)
                .append(EnumChatFormatting.AQUA)
                .append(formatNumber(amount))
                .append(StatCollector.translateToLocal("machine.nanoscale.unit.liter"))
                .append(EnumChatFormatting.GRAY)
                .append(" | ")
                .append(impurityLabel)
                .append(": ")
                .append(EnumChatFormatting.RED)
                .append(entry.getInteger("tankImpurity" + type))
                .append(StatCollector.translateToLocal("machine.nanoscale.unit.percent"))
                .append(EnumChatFormatting.RESET);
            currentTip.add(line.toString());
        }
        if (!any) {
            currentTip.add(
                EnumChatFormatting.GRAY + immersionLabel
                    + ": "
                    + EnumChatFormatting.DARK_GRAY
                    + emptyLabel
                    + EnumChatFormatting.RESET);
        }
    }

    @Override
    public boolean onWireCutterRightClick(ForgeDirection side, ForgeDirection wrenchingSide, EntityPlayer aPlayer,
        float aX, float aY, float aZ, ItemStack aTool) {
        if (!astralArrayUnlocked) return false;

        // Mode 1's recipe runs on the main thread, so pulling the array out from under it is refused.
        if (machineMode == MODE_ONE_STEP_CIRCUIT_POOL && getBaseMetaTileEntity() != null
            && getBaseMetaTileEntity().isActive()) {
            chat(aPlayer, "machine.nanoscale.cannot_extract_running");
            return true;
        }

        ItemStack starArray = CustomItemList.astralArrayFabricator.get(1);
        addOutputPartial(starArray);
        if (starArray.stackSize <= 0) {
            astralArrayUnlocked = false;
            if (machineMode == MODE_ONE_STEP_CIRCUIT_POOL) {
                // The mode and its button vanish with the array; the machine falls back to its threads.
                setMachineMode(MODE_THREADS);
            }
            markDirty();
        }
        return true;
    }

    public void construct(ItemStack stackSize, boolean hintsOnly) {
        buildPiece(STRUCTURE_PIECE_MAIN, stackSize, hintsOnly, HORIZONTAL_OFFSET, VERTICAL_OFFSET, DEPTH_OFFSET);
    }

    @Override
    public int survivalConstruct(ItemStack stackSize, int elementBudget, ISurvivalBuildEnvironment env) {
        if (mMachine) return -1;
        return survivalBuildPiece(
            STRUCTURE_PIECE_MAIN,
            stackSize,
            HORIZONTAL_OFFSET,
            VERTICAL_OFFSET,
            DEPTH_OFFSET,
            elementBudget,
            env,
            false,
            true);
    }

    @Override
    public IMetaTileEntity newMetaEntity(IGregTechTileEntity aTileEntity) {
        return new MTNanoScaleFoundry(mName);
    }

    @Override
    @SideOnly(Side.CLIENT)
    protected SoundResource getActivitySoundLoop() {
        return SoundResource.GT_MACHINES_NANOCHIP;
    }

    @Override
    protected MultiblockTooltipBuilder createTooltip() {
        MultiblockTooltipBuilder tt = new MultiblockTooltipBuilder();
        tt.addMachineType(StatCollector.translateToLocal("machine.nanoscale.machinetype"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.desc"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.flavour"))
            .addSeparator()
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.selection.header"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.selection.multimode"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.selection.modes1"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.selection.modes2"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.selection.pool"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.selection.limits"))
            .addSeparator()
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.special.header"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.special.conversion"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.special.matrix"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.special.board"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.special.optical"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.special.auxiliary"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.special.etching"))
            .addSeparator()
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.astral.header"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.astral.enable"))
            .addInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.astral.wirecutter"))
            .addStructureInfo(StatCollector.translateToLocal("machine.nanoscale.tooltip.3"))
            .toolTipFinisher();
        return tt;
    }

    @Override
    public ITexture[] getTexture(IGregTechTileEntity aBaseMetaTileEntity, ForgeDirection side, ForgeDirection facing,
        int colorIndex, boolean aActive, boolean aRedstone) {
        ITexture casing = TextureFactory
            .of(Casings.NanochipMeshInterfaceCasing.getBlock(), Casings.NanochipMeshInterfaceCasing.getBlockMeta());
        if (side == facing) {
            ITexture overlay = TextureFactory
                .of(aActive ? OVERLAY_FRONT_NANOCHIP_ASSEMBLY_COMPLEX_ACTIVE : OVERLAY_FRONT_NANOCHIP_ASSEMBLY_COMPLEX);
            return new ITexture[] { casing, overlay };
        }
        return new ITexture[] { casing };
    }

    @Override
    protected boolean isEnablePerfectOverclock() {
        return true;
    }

    @Override
    protected float getEuModifier() {
        // Global Nano-Scale Foundry buff: consume 50% of the original machine's EU.
        return 0.5F;
    }

    @Override
    protected float getSpeedBonus() {
        // Global Nano-Scale Foundry buff: 2x speed => 0.5 duration modifier.
        return 0.5F;
    }

    @Override
    public int getMaxParallelRecipes() {
        return Integer.MAX_VALUE;
    }

    private static class OpticalTaskData {

        private final List<FluidStack> waters;
        private float waterDiscount = 1.0F;
        private float speedModifier = 1.0F;
        private float euModifier = 1.0F;

        OpticalTaskData(FluidStack first, FluidStack second) {
            waters = Arrays.asList(first.copy(), second.copy());
            for (FluidStack water : waters) {
                if (Materials.Grade3PurifiedWater.getFluid(1)
                    .isFluidEqual(water)) waterDiscount *= 0.8F;
                if (Materials.Grade4PurifiedWater.getFluid(1)
                    .isFluidEqual(water)) waterDiscount *= 0.6F;
                if (Materials.Grade5PurifiedWater.getFluid(1)
                    .isFluidEqual(water)) speedModifier *= 0.9F;
                if (Materials.Grade6PurifiedWater.getFluid(1)
                    .isFluidEqual(water)) speedModifier *= 0.7F;
                if (Materials.Grade7PurifiedWater.getFluid(1)
                    .isFluidEqual(water)) euModifier *= 0.9F;
                if (Materials.Grade8PurifiedWater.getFluid(1)
                    .isFluidEqual(water)) euModifier *= 0.7F;
            }
        }
    }

    private class BoardTankState {

        private static final int CAPACITY = 1_000_000;
        private static final int IMPURITY_THRESHOLD = 1000;
        private static final int IMPURITY_INCREASE = 100;

        private final Map<Integer, BoardTank> tanks = new LinkedHashMap<>();
        private int autoFlushPercentage = 100;

        BoardTankState() {
            for (int type = 1; type <= getBoardTankTypeCount(); type++) {
                tanks.put(type, new BoardTank(type));
            }
        }

        BoardTank getTank(int type) {
            return tanks.get(type);
        }

        boolean canProcess(GTRecipe recipe) {
            int type = recipe.getMetadataOrDefault(BoardProcessingModuleFluidKey.INSTANCE, 1);
            BoardTank tank = getTank(type);
            return tank != null && tank.canProcess() && tank.getImpurityPercentage() < autoFlushPercentage / 100.0;
        }

        float getDurationMultiplier(GTRecipe recipe) {
            int type = recipe.getMetadataOrDefault(BoardProcessingModuleFluidKey.INSTANCE, 1);
            BoardTank tank = getTank(type);
            return tank == null ? 1.0F : tank.getDurationMultiplier();
        }

        void addProcessed(int type, long amount) {
            BoardTank tank = getTank(type);
            if (tank != null) tank.addProcessed(amount);
        }

        void tick(MTNanoScaleFoundry machine, WorkThread thread) {
            for (BoardTank tank : tanks.values()) {
                boolean inUse = thread.getTasks()
                    .stream()
                    .anyMatch(
                        task -> task.getModuleData() instanceof BoardTaskData board ? board.type == tank.type
                            : tank.type == 1);
                if (!inUse && (tank.flushRequested || tank.pendingFlush != null
                    || tank.getImpurityPercentage() >= autoFlushPercentage / 100.0)) {
                    tank.flush(machine);
                }
            }
            // Draining a full or dirty bath needs no input snapshots. Only open a window for actual refill work.
            if (tanks.values()
                .stream()
                .noneMatch(BoardTank::needsFill)) return;
            machine.startRecipeProcessing();
            try {
                ArrayList<FluidStack> fluids = machine.getBoardFluidStacks(thread);
                for (BoardTank tank : tanks.values()) tank.fill(fluids);
            } finally {
                machine.endRecipeProcessing();
            }
        }

        void writeToNBT(NBTTagCompound tag) {
            tag.setInteger("autoFlush", autoFlushPercentage);
            NBTTagList list = new NBTTagList();
            for (BoardTank tank : tanks.values()) {
                NBTTagCompound tankTag = new NBTTagCompound();
                tankTag.setInteger("type", tank.type);
                tankTag.setInteger("fluidAmount", tank.fluidAmount);
                tankTag.setInteger("impurityAmount", tank.impurityAmount);
                tankTag.setLong("processedItemsLong", tank.processedItems);
                tankTag.setBoolean("flushRequested", tank.flushRequested);
                if (tank.pendingFlush != null) {
                    tankTag.setTag("pendingFlush", tank.pendingFlush.writeToNBT(new NBTTagCompound()));
                }
                if (tank.storedFluid != null) {
                    tankTag.setTag("stored", tank.storedFluid.writeToNBT(new NBTTagCompound()));
                }
                if (tank.impurityFluid != null) {
                    tankTag.setTag("impurity", tank.impurityFluid.writeToNBT(new NBTTagCompound()));
                }
                list.appendTag(tankTag);
            }
            tag.setTag("tanks", list);
        }

        void readFromNBT(NBTTagCompound tag) {
            autoFlushPercentage = tag.hasKey("autoFlush") ? Math.max(1, Math.min(100, tag.getInteger("autoFlush")))
                : 100;
            NBTTagList list = tag.getTagList("tanks", 10);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound tankTag = list.getCompoundTagAt(i);
                BoardTank tank = getTank(tankTag.getInteger("type"));
                if (tank == null) continue;
                tank.fluidAmount = Math.max(0, Math.min(CAPACITY, tankTag.getInteger("fluidAmount")));
                tank.impurityAmount = Math.max(0, Math.min(tank.fluidAmount, tankTag.getInteger("impurityAmount")));
                tank.flushRequested = tankTag.getBoolean("flushRequested");
                tank.processedItems = Math.max(
                    0,
                    tankTag.hasKey("processedItemsLong") ? tankTag.getLong("processedItemsLong")
                        : tankTag.getInteger("processedItems"));
                tank.storedFluid = tankTag.hasKey("stored")
                    ? FluidStack.loadFluidStackFromNBT(tankTag.getCompoundTag("stored"))
                    : null;
                tank.impurityFluid = tankTag.hasKey("impurity")
                    ? FluidStack.loadFluidStackFromNBT(tankTag.getCompoundTag("impurity"))
                    : null;
                tank.pendingFlush = tankTag.hasKey("pendingFlush")
                    ? FluidStack.loadFluidStackFromNBT(tankTag.getCompoundTag("pendingFlush"))
                    : null;
                // The numeric amount is authoritative. Rebuild derived fluid stacks, including older saves
                // with missing impurity tags that would otherwise remain stuck at 100% forever.
                FluidStack required = boardTankFluid(tank.type);
                tank.storedFluid = tank.fluidAmount > 0 && required != null ? new FluidStack(required, tank.fluidAmount)
                    : null;
                tank.updateImpurityFluid();
            }
        }
    }

    private class BoardTank {

        private final int type;
        private FluidStack storedFluid;
        private FluidStack impurityFluid;
        private int fluidAmount;
        private int impurityAmount;
        private long processedItems;
        private FluidStack pendingFlush;
        private boolean flushRequested;

        BoardTank(int type) {
            this.type = type;
        }

        boolean canProcess() {
            if (flushRequested || pendingFlush != null || storedFluid == null || fluidAmount <= 0) return false;
            if (getFillPercentage() < 0.5) return false;
            if (getImpurityPercentage() >= 1.0) return false;
            FluidStack required = boardTankFluid(type);
            return required != null && storedFluid.isFluidEqual(required);
        }

        float getDurationMultiplier() {
            double impurity = getImpurityPercentage();
            if (impurity <= 0.15) {
                return (float) (0.7 + impurity * 2);
            } else if (impurity >= 0.65) {
                return (float) (1 + 2 * (impurity - 0.65));
            }
            return 1.0F;
        }

        double getFillPercentage() {
            return (double) fluidAmount / BoardTankState.CAPACITY;
        }

        double getImpurityPercentage() {
            if (fluidAmount <= 0) return 0;
            return (double) impurityAmount / fluidAmount;
        }

        void addProcessed(long amount) {
            if (storedFluid == null || amount <= 0) {
                processedItems = amount > Long.MAX_VALUE - processedItems ? Long.MAX_VALUE : processedItems + amount;
                return;
            }
            long total = amount > Long.MAX_VALUE - processedItems ? Long.MAX_VALUE : processedItems + amount;
            long increments = total / BoardTankState.IMPURITY_THRESHOLD;
            processedItems = total % BoardTankState.IMPURITY_THRESHOLD;
            if (increments == 0) return;
            int increase = (int) (BoardTankState.IMPURITY_INCREASE / Math.pow(getFillPercentage(), 1.5));
            long available = fluidAmount - impurityAmount;
            long impurityIncrease = increase <= 0 || increments > available / increase ? available
                : increments * increase;
            impurityAmount += (int) impurityIncrease;
            updateImpurityFluid();
        }

        boolean needsFill() {
            return !flushRequested && pendingFlush == null && fluidAmount < BoardTankState.CAPACITY;
        }

        void fill(ArrayList<FluidStack> inputs) {
            if (!needsFill()) return;
            FluidStack required = boardTankFluid(type);
            if (required == null) return;
            int collected = 0;
            for (FluidStack input : inputs) {
                if (!input.isFluidEqual(required)) continue;
                int taken = Math.min(input.amount, BoardTankState.CAPACITY - fluidAmount - collected);
                if (taken <= 0) continue;
                input.amount -= taken;
                collected += taken;
            }
            if (collected > 0) {
                int committed = collected;
                afterInputSettlement(() -> {
                    fluidAmount += committed;
                    storedFluid = new FluidStack(required, fluidAmount);
                    updateImpurityFluid();
                    markDirty();
                });
            }
        }

        void flush(MTNanoScaleFoundry machine) {
            if (storedFluid == null || impurityFluid == null) return;
            if (pendingFlush == null) {
                impurityAmount = fluidAmount;
                pendingFlush = new FluidStack(
                    impurityFluid.getFluid(),
                    impurityFluid.getFluid() == Materials.PrismaticGas.mFluid ? impurityAmount / 4 : impurityAmount);
            }
            FluidEjectionHelper output = new FluidEjectionHelper(
                machine.getOutputHatches(new FluidStack[] { pendingFlush }),
                true);
            output.ejectStack(pendingFlush);
            output.commit();
            machine.markDirty();
            if (pendingFlush.amount > 0) return;
            pendingFlush = null;
            storedFluid = null;
            impurityFluid = null;
            fluidAmount = 0;
            impurityAmount = 0;
            processedItems = 0;
            flushRequested = false;
        }

        private void updateImpurityFluid() {
            impurityFluid = boardTankImpurity(type);
            if (impurityFluid != null) impurityFluid.amount = impurityAmount;
        }
    }
}
