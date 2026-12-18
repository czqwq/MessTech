package com.MessTech.common.machine.steam;

import gregtech.api.recipe.RecipeMap;
import gregtech.api.recipe.RecipeMaps;

/**
 * StructureLib slices, ordered front to back and top to bottom, as exported by docs/steam/preview.html.
 * C is the shared hatch/casing region. A dash requires air and a space skips the position.
 */
public enum MTSteamMachineType {

    // spotless:off
    EXTRUDER("extruder", RecipeMaps.extruderRecipes, 16, 24, 2, new String[][] {
        { "  -------  ", "  -------  ", "  -------  ", "  -------  ", "  -------  ", "  -CC~CC-  ", "  CCCCCCC  " },
        { " --------- ", " --------- ", " --------- ", " GG------- ", " GG------- ", " FFFFFFFFF ", " CCCCCCCCC " },
        { "-----------", "-CC--------", "FGCFM-M-MC-", "FCCFG-G-GG-", "FCCFPPPPPC-", "FCCFCCCCCC-", "CCCCCCCCCCC" },
        { "--GPPPPPG--", "-CP-----P--", "-GCCM-M-MC-", "-CCMCMCMCCM", "-CCCC-C-CC-", "-CCCCCCCCC-", "CCCCCCCCCCC" },
        { "-----------", "-CC--------", "FGCFM-M-MC-", "FCCFG-G-GC-", "FCCFPPPPPC-", "FCCFCCCCCC-", "CCCCCCCCCCC" },
        { " --------- ", " --------- ", " -P-----P- ", " -P-----P- ", " -P-----P- ", " FPFFFFFPF ", " CCCCCCCCC " },
        { "  -------  ", "  -------  ", "  -------  ", "  -------  ", "  -------  ", "  -------  ", "  CCCCCCC  " }
    }),

    BENDER("bender", RecipeMaps.benderRecipes, 16, 24, 3, new String[][] {
        { " ------- ", " ------- ", " ------- ", " -CC~CC- ", " CCCCCCC " },
        { "-FC-C-CF-", "-FG-G-GF-", "FFG-G-GFF", "CCCCCCCCC", "CCCCCCCCC" },
        { "--P-P-P--", "--M-M-M--", "F-M-M-M-F", "CCCCCCCCC", "CCCCCCCCC" },
        { "--P-P-P--", "--M-M-M--", "F-M-M-M-F", "CCCCCCCCC", "CCCCCCCCC" },
        { "-FC-C-CF-", "-FG-G-GF-", "FFG-G-GFF", "CCCCCCCCC", "CCCCCCCCC" },
        { " ------- ", " PPPPPPP ", " ------- ", " ------- ", " CCCCCCC " }
    }),

    ASSEMBLER("assembler", RecipeMaps.assemblerRecipes, 12, 16, 2, new String[][] {
        { "  -----------  ", "  -----------  ", "  -----------  ", "  -----------  ", "  -----------  ", "  --CCC~CC---  ", "  CCCCCCCCCCC  " },
        { " ------------- ", " CPC--CPC--CPC ", " FGF--FGF--FGF ", " FCF--FCF--FCF ", " FCF--FCF--FCF ", " FCFFFFCFFFFCF ", " CCCCCCCCCCCCC " },
        { "---------------", "-CPC--CPC--CPC-", "--M----M----M--", "---------------", "-PPPPPPPPPPPPP-", "CCCCCCCCCCCCCCC", "CCCCCCCCCCCCCCC" },
        { "--GPPPPGPPPPG--", "-CPC--CPC--CPC-", "--G----G----G--", "---------------", "MMMMMMMMMMMMMMM", "CCCCCCCCCCCCCCC", "CCCCCCCCCCCCCCC" },
        { "---------------", "-CPC--CPC--CPC-", "--M----M----M--", "---------------", "-PPPPPPPPPPPPP-", "CCCCCCCCCCCCCCC", "CCCCCCCCCCCCCCC" },
        { " ------------- ", " CPC--CPC--CPC ", " FGF--FGF--FGF ", " FCF--FCF--FCF ", " FCF--FCF--FCF ", " FCFFFFCFFFFCF ", " CCCCCCCCCCCCC " },
        { "  -----------  ", "  -----------  ", "  -----------  ", "  -----------  ", "  -----------  ", "  -----------  ", "  CCCCCCCCCCC  " }
    }),

    CIRCUIT_ASSEMBLER("circuitAssembler", RecipeMaps.circuitAssemblerRecipes, 12, 16, 3, new String[][] {
        { "  -------  ", "  -------  ", "  -------  ", "  -------  ", "  -------  ", "  -CC~CC-  ", "  CCCCCCC  " },
        { " --------- ", " CCCCCCCCC ", " FVVVCVVVF ", " FVVVCVVVF ", " FVVVCVVVF ", " CCCCCCCCC ", " CCCCCCCCC " },
        { "-----------", "-CVCVVVCVC-", "-V-------V-", "-V-------V-", "-V-------V-", "-CCCCCCCCC-", "CCCCCCCCCCC" },
        { "-----------", "-CVCVVVCVC-", "-V-------V-", "-V-------V-", "-VPPPPPPPV-", "-CCCCCCCCC-", "CCCCCCCCCCC" },
        { "---G---G---", "-CVGVVVGVC-", "-V-G---G-V-", "-V-M---M-V-", "-VMMMMMMMV-", "CCCCCCCCCC-", "CCCCCCCCCCC" },
        { "---P---P---", "-CVCVVVCVC-", "-V-------V-", "-V-------V-", "-VPPPPPPPV-", "-CCCCCCCCC-", "CCCCCCCCCCC" },
        { "---P---P---", "-CVCVVVCVC-", "-V-------V-", "-V-------V-", "-V-------V-", "-CCCCCCCCC-", "CCCCCCCCCCC" },
        { " --PPCPP-- ", " CCCCCCCCC ", " FVVVCVVVF ", " FVVVCVVVF ", " FVVVCVVVF ", " CCCCCCCCC ", " CCCCCCCCC " },
        { "  ---P---  ", "  ---P---  ", "  ---P---  ", "  ---P---  ", "  ---P---  ", "  ---P---  ", "  CCCCCCC  " }
    }),

    LATHE("lathe", RecipeMaps.latheRecipes, 16, 24, 3, new String[][] {
        { " ----------- ", " ----------- ", " G---------- ", " G---------- ", " ---CC~CC--- ", " CCCCCCCCCCC " },
        { "-------------", "CCC----G-----", "CCGM---G--CG-", "CCCPPPPCPPCG-", "CCCFFFFFFFFF-", "CCCCCCCCCCCCC" },
        { "PPP----------", "CCC----M-----", "CCGMMMMMMMCCG", "CCC----C--CC-", "CCCCCCCCCCCCC", "CCCCCCCCCCCCC" },
        { "-------------", "CCC----------", "CCGM------CC-", "CCCPPPPCPPCC-", "CCCFFFFFFFFF-", "CCCCCCCCCCCCC" },
        { " ----------- ", " ----------- ", " ----------- ", " ----------- ", " ----------- ", " CCCCCCCCCCC " }
    }),

    CUTTER("cutter", RecipeMaps.cutterRecipes, 16, 24, 3, new String[][] {
        { "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  CC~CC  ", "  CCCCC  " },
        { " ------- ", " ------- ", " ------- ", " ------- ", " ------- ", " -PMMMP- ", " CCCCCCC ", " CCCCCCC " },
        { "---------", "---------", "---------", "---------", "-V-----V-", "-VP---PV-", "-CCCCCCC-", "CCCCCCCCC" },
        { "---------", "---------", "----M----", "----M----", "-V--M--V-", "-VPMMMPV-", "-CCCCCCC-", "CCCCCCCCC" },
        { "-CCCCCCC-", "-F--M--F-", "-F--M--F-", "-F--M--F-", "-F--M--F-", "-FP-M-PF-", "-CCCCCCC-", "CCCCCCCCC" },
        { "-PPPGPPP-", "-C--G--C-", "-C--M--C-", "-GGGGGGG-", "-C--M--C-", "-CP-M-PC-", "CCCCCCCC-", "CCCCCCCCC" },
        { "-CCCCCCC-", "-F--M--F-", "-F--M--F-", "-F--M--F-", "-F--M--F-", "-FP-M-PF-", "-CCCCCCC-", "CCCCCCCCC" },
        { "---------", "---------", "----M----", "----M----", "-V--M--V-", "-VPMMMPV-", "-CCCCCCC-", "CCCCCCCCC" },
        { "---------", "---------", "---------", "---------", "-V-----V-", "-VP---PV-", "-CCCCCCC-", "CCCCCCCCC" },
        { " ------- ", " ------- ", " ------- ", " ------- ", " ------- ", " -PMMMP- ", " CCCCCCC ", " CCCCCCC " },
        { "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  CCCCC  " }
    }),

    EXTRACTOR("extractor", RecipeMaps.extractorRecipes, 16, 24, 3, new String[][] {
        { "-----", "-----", "-----", "-----", "-----", "CC~CC", "CCCCC" },
        { "-----", "-CCC-", "-FVF-", "-FVF-", "-FVF-", "-CCC-", "CCCCC" },
        { "--G--", "GCCCG", "PVMVP", "PVMVP", "PV-VP", "PCCCP", "CCCCC" },
        { "-----", "-CCC-", "-FVF-", "-FVF-", "-FVF-", "-CCC-", "CCCCC" },
        { " --- ", " -P- ", " -P- ", " -P- ", " -P- ", " -P- ", " CCC " }
    }),

    FLUID_EXTRACTION("fluidExtraction", RecipeMaps.fluidExtractionRecipes, 16, 24, 3, new String[][] {
        { " --------- ", " --------- ", " --------- ", " --------- ", " --------- ", " --------- ", " --CC~CC-- ", " CCCCCCCCC " },
        { "-----------", "-----------", "-----------", "-----------", "-----------", "--PPPPPPP--", "--C--C--C--", "CCCCCCCCCCC" },
        { "-----------", "-------CCC-", "-------FVF-", "-CCC---FVF-", "-FHF---FVF-", "-FHF---FVF-", "-CCC---CCP-", "CCCCCCCCCCC" },
        { "--PPPPPPP--", "--P----CGC-", "--P----VPV-", "-CGC---VPV-", "-CPC---VPV-", "-CPC---VPV-", "-CCCCCCCCPC", "CCCCCCCCCCC" },
        { "-----------", "-------CCC-", "-------FVF-", "-CCC---FVF-", "-FHF---FVF-", "-FHF---FVF-", "-CCC---CCP-", "CCCCCCCCCCC" },
        { " --------- ", " --------- ", " --------- ", " --------- ", " --------- ", " --------- ", " --------- ", " CCCCCCCCC " }
    }),

    HAMMER("hammer", RecipeMaps.hammerRecipes, 16, 24, 3, new String[][] {
        { " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " CC~CC ", " CCCCC " },
        { " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " CCCCC " },
        { "-------", "-------", "-CCCCC-", "-G---G-", "-F-G-F-", "-FMMMF-", "-F---F-", "-FMMMF-", "CCCCCCC", "CCCCCCC" },
        { "---G---", "PPPGPPP", "PCCGCCP", "PC-P-CP", "PCMGMCP", "PCMMMCP", "PC---CP", "PCMMMCP", "PCCCCCP", "CCCCCCC" },
        { "-------", "-------", "-CCCCC-", "-G---G-", "-F-G-F-", "-FMMMF-", "-F---F-", "-FMMMF-", "CCCCCCC", "CCCCCCC" },
        { " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " CCCCC " },
        { "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  CCC  " }
    }),

    MACERATOR("macerator", RecipeMaps.maceratorRecipes, 24, 32, 3, new String[][] {
        { " GCCCCCG ", " ------- ", " ------- ", " ------- ", " -CC~CC- ", " -CCCCC- " },
        { " CCCCCCC ", " PPPPPPP ", " FCCCCCF ", " FCG-GCF ", " CCCCCCC ", " CCCCCCC " },
        { "-C-----C-", "-P-----P-", "--C---C--", "--CM-MC--", "-CCCCCCC-", "CCCCCCCCC" },
        { "-C-----C-", "PP-----PP", "P-C---C-P", "P-CM-MC-P", "PCCCCCCCP", "CCCCCCCCC" },
        { "-C-----C-", "-P-----P-", "--C---C--", "--CM-MC--", "-CCCCCCC-", "CCCCCCCCC" },
        { " CCCCCCC ", " PPPPPPP ", " FCCCCCF ", " FCG-GCF ", " CCCCCCC ", " CCCCCCC " },
        { " GCCCCCG ", " ------- ", " ------- ", " ------- ", " ------- ", " -CCCCC- " }
    }),

    ALLOY_SMELTER("alloySmelter", RecipeMaps.alloySmelterRecipes, 16, 24, 3, new String[][] {
        { "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  CC~CC  ", "  CCCCC  " },
        { " ------- ", " ------- ", " ------- ", " ------- ", " CCC-CCC ", " CVC-CVC ", " CHC-CHC ", " CCCCCCC ", " CCCCCCC " },
        { "---------", "---------", "---------", "--P---P--", "-CCC-CCC-", "-C-CVC-C-", "PCHCVCHCP", "-CCCCCCC-", "CCCCCCCCC" },
        { "----H----", "----H----", "---CCC---", "--CCCCC--", "-CCC-CCC-", "-C-CGC-C-", "PCHCGCHCP", "-CCCCCCC-", "CCCCCCCCC" },
        { "---------", "---------", "---------", "--P---P--", "-CCC-CCC-", "-C-C-C-C-", "PCHC-CHCP", "-CCCCCCC-", "CCCCCCCCC" },
        { " ------- ", " ------- ", " ------- ", " ------- ", " CCC-CCC ", " CVC-CVC ", " CHC-CHC ", " CCCCCCC ", " CCCCCCC " },
        { "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  CCCCC  " }
    }),

    CHEMICAL_BATH("chemicalBath", RecipeMaps.chemicalBathRecipes, 12, 16, 3, new String[][] {
        { "  ---------  ", "  ---------  ", "  ---------  ", "  ---------  ", "  ---------  ", "  --CC~CC--  ", "  CCCCCCCCC  " },
        { " ----------- ", " ----------- ", " PPPPPPPPPPP ", " CVVVVCVVVVC ", " CVVVVCVVVVC ", " CCCCCCCCCCC ", " CCCCCCCCCCC " },
        { "-------------", "-------------", "-P---------P-", "-V----C----V-", "-V----C----V-", "CCCCCCCCCCCCC", "CCCCCCCCCCCCC" },
        { "-------------", "-------------", "-P---------P-", "-V----C----V-", "-V----C----V-", "-CCCCCCCCCCC-", "CCCCCCCCCCCCC" },
        { "-CCGCCCCCGCC-", "-F-P--F--P-F-", "-F-P--F--P-F-", "-FFFF-F-FFFF-", "-F----F----F-", "-CCCCCCCCCCC-", "CCCCCCCCCCCCC" },
        { "-------------", "-P----P----P-", "-P---------P-", "-V----C----V-", "-V----C----V-", "CCCCCCCCCCCCC", "CCCCCCCCCCCCC" },
        { " ----------- ", " P----P----P ", " PPPPPPPPPPP ", " CVVVVCVVVVC ", " CVVVVCVVVVC ", " CCCCCCCCCCC ", " CCCCCCCCCCC " },
        { " ----------- ", " PPPPPPPPPPP ", " P---------P ", " P---------P ", " P---------P ", " ----------- ", " -CCCCCCCCC- " }
    }),

    FLUID_SOLIDIFIER("fluidSolidifier", RecipeMaps.fluidSolidifierRecipes, 16, 24, 3, new String[][] {
        { "  -------  ", "  -------  ", "  -------  ", "  ----PMP  ", "  -CC~CCC  ", "  CCCCCCC  " },
        { " --------- ", " --------- ", " --------- ", " ----MFFFM ", " ----CCCCC ", " CCCCCCCCC " },
        { "-CVC-------", "-HHH-------", "-F-F-------", "-P-FPF---FP", "-CCCCCCCCCC", "CCCCCCCCCCC" },
        { "-CCPPG-----", "-HHH-G-----", "--P----G---", "-PP-MF-G-FM", "CCCCCCCCCCC", "CCCCCCCCCCC" },
        { "-CCC-------", "-HHH-------", "-F-F-------", "-P-FPF---FP", "-CCCCCCCCCC", "CCCCCCCCCCC" },
        { " --------- ", " --------- ", " --------- ", " ----MFFFM ", " ----CCCCC ", " CCCCCCCCC " },
        { "  -------  ", "  -------  ", "  -------  ", "  ----PMP  ", "  ----CCC  ", "  CCCCCCC  " }
    }),

    SIFTER("sifter", RecipeMaps.sifterRecipes, 24, 32, 3, new String[][] {
        { "  ------ ", "  ------ ", "  ------ ", "  ------ ", "  ------ ", "  CC~CCC ", "  CCCCCC " },
        { " CFFFFFC ", " CCGCCCC ", " C-----C ", " CCCCGCC ", " C-----C ", " CCGCCCC ", " CCCCCCC " },
        { "--PPPPP--", "-CFFFFFC-", "---------", "-CF-F-FC-", "---------", "-CFFFFFC-", "CCCCCCCCC" },
        { "--P---P--", "-C-----C-", "---------", "-CF-F-FC-", "---------", "-C-----C-", "CCCCCCCCC" },
        { "--P---P--", "PCFFFFFCP", "P-------P", "PCF-F-FCP", "P-------P", "CCFFFFFCC", "CCCCCCCCC" },
        { "--P---P--", "PC-----CP", "---------", "-CF-F-FC-", "---------", "-C-----C-", "CCCCCCCCC" },
        { "--PPPPP--", "-CFFFFFC-", "---------", "-CF-F-FC-", "---------", "-CFFFFFC-", "CCCCCCCCC" },
        { " CFFFFFC ", " CCCCGCC ", " C-----C ", " CCGCCCC ", " C-----C ", " CCCCGCC ", " CCCCCCC " },
        { "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  CCCCC  " }
    }),

    THERMAL_CENTRIFUGE("thermalCentrifuge", RecipeMaps.thermalCentrifugeRecipes, 12, 16, 3, new String[][] {
        { "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  --G--  ", "  --P--  ", "  --P--  ", "  --G--  ", "  --P--  ", "  CC~CC  ", "  CCCCC  " },
        { " ------- ", " ------- ", " ------- ", " --CCC-- ", " --PPP-- ", " --VVV-- ", " --VVV-- ", " --PPP-- ", " --HHH-- ", " --CCC-- ", " CCCCCCC " },
        { "---------", "---CCC---", "---GGG---", "--CCCCC--", "--F---F--", "--F---F--", "--F---F--", "--F---F--", "--F---F--", "--CCCCC--", "CCCCCCCCC" },
        { "---------", "--C-C-C--", "--G---G--", "-CC---CC-", "-P-----P-", "-V--M--V-", "-V-----V-", "-P--M--P-", "-H-----H-", "-CCCCCCC-", "CCCCCCCCC" },
        { "----G----", "--CCGCC--", "--G-G-G--", "-CC-G-CC-", "GP--G--PG", "PV-MGM-VP", "PV--G--VP", "GP-MGM-PG", "PH--G--HP", "-CCCCCCC-", "CCCCCCCCC" },
        { "---------", "--C-C-C--", "--G---G--", "-CC---CC-", "-P-----P-", "-V--M--V-", "-V-----V-", "-P--M--P-", "-H-----H-", "-CCCCCCC-", "CCCCCCCCC" },
        { "---------", "---CCC---", "---GGG---", "--CCCCC--", "--F---F--", "--F---F--", "--F---F--", "--F---F--", "--F---F--", "--CCCCC--", "CCCCCCCCC" },
        { " ------- ", " ------- ", " ------- ", " --CCC-- ", " --PPP-- ", " --VVV-- ", " --VVV-- ", " --PPP-- ", " --HHH-- ", " --CCC-- ", " CCCCCCC " },
        { "  -----  ", "  -----  ", "  -----  ", "  -----  ", "  --G--  ", "  --P--  ", "  --P--  ", "  --G--  ", "  --P--  ", "  -----  ", "  CCCCC  " }
    }),

    CENTRIFUGE("centrifuge", RecipeMaps.centrifugeRecipes, 12, 16, 3, new String[][] {
        { "   -----   ", "   -----   ", "   -----   ", "   -----   ", "   -----   ", "   CC~CC   ", "   CCCCC   " },
        { "   -----   ", "   -----   ", "   -CCC-   ", "   -FVF-   ", "   -FVF-   ", "   PCCCP   ", "   CCCCC   " },
        { "  -------  ", "  ---P---  ", "  --CMC--  ", "  --VGV--  ", "  --VGV--  ", "  P-CCC-P  ", "  CCCCCCC  " },
        { " --------- ", " --------- ", " ---CMC--- ", " ---FVF--- ", " ---FVF--- ", " P--CCC--P ", " CCCCCCCCC " },
        { "-----------", "-----C-----", "-CCC-M-CCC-", "-FVF---FVF-", "-FVF---FVF-", "-CCC---CCC-", "CCCCCCCCCCC" },
        { "-----G-----", "--P-CGC-P--", "-CMMMGMMMC-", "-VGV-G-VGV-", "-VGV-G-VGV-", "CCCC-G-CCCC", "CCCCCCCCCCC" },
        { "-----------", "-----C-----", "-CCC-M-CCC-", "-FVF---FVF-", "-FVF---FVF-", "-CCC---CCC-", "CCCCCCCCCCC" },
        { " --------- ", " --------- ", " ---CMC--- ", " ---FVF--- ", " ---FVF--- ", " P--CCC--P ", " CCCCCCCCC " },
        { "  -------  ", "  ---P---  ", "  --CMC--  ", "  --VGV--  ", "  --VGV--  ", "  P-CCC-P  ", "  CCCCCCC  " },
        { "   -----   ", "   -----   ", "   -CCC-   ", "   -FVF-   ", "   -FVF-   ", "   PCCCP   ", "   CCCCC   " },
        { "    ---    ", "    ---    ", "    ---    ", "    ---    ", "    ---    ", "    ---    ", "    CCC    " }
    }),

    FLUID_HEATER("fluidHeater", RecipeMaps.fluidHeaterRecipes, 16, 24, 3, new String[][] {
        { " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " CC~CC ", " CCCCC " },
        { "-CCCCC-", "-F---F-", "-F---F-", "-F---F-", "-HHHHH-", "-CCCCC-", "CCCCCCC" },
        { "GPG-GPG", "P-P-P-P", "P-P-P-P", "P-P-P-P", "P-PPP-P", "CCCCCCC", "CCCCCCC" },
        { "-CCCCC-", "-FVVVF-", "-FVVVF-", "-FVVVF-", "-HHHHH-", "-CCCCC-", "CCCCCCC" },
        { " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " CCCCC " }
    }),

    COMPRESSOR("compressor", RecipeMaps.compressorRecipes, 16, 24, 3, new String[][] {
        { " ----- ", " ----- ", " ----- ", " ----- ", " CC~CC ", " CCCCC " },
        { " PCPCP ", " CCCCC ", " CGGGC ", " CCCCC ", " CCCCC ", " CCCCC " },
        { "-P---P-", "-F---F-", "--GPG--", "CF---FC", "CCCCCCC", "CCCCCCC" },
        { "-P---P-", "-F---F-", "--GPG--", "-F---F-", "-CCCCC-", "CCCCCCC" },
        { "-P---P-", "-FMMMF-", "--MMM--", "-FMMMF-", "-CCCCC-", "CCCCCCC" },
        { "-P---P-", "-F---F-", "-------", "-F---F-", "CCCCCC-", "CCCCCCC" },
        { "-P---P-", "-FMMMF-", "--MMM--", "-FMMMF-", "-CCCCC-", "CCCCCCC" },
        { "-P---P-", "-F---F-", "--GPG--", "-F---F-", "-CCCCC-", "CCCCCCC" },
        { "-P---P-", "-F---F-", "--GPG--", "CF---FC", "CCCCCCC", "CCCCCCC" },
        { " PCPCP ", " CCCCC ", " CGGGC ", " CCCCC ", " CCCCC ", " CCCCC " },
        { "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  CCC  " }
    }),

    FURNACE("furnace", RecipeMaps.furnaceRecipes, 24, 32, 3, new String[][] {
        { " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " ----- ", " CC~CC ", " CCCCC " },
        { " ----- ", " ----- ", " ----- ", " ----- ", " -CCC- ", " GCCCG ", " CCVCC ", " HCHCH ", " CCCCC ", " CCCCC " },
        { "-------", "-------", "---P---", "---H---", "--GGG--", "-C---C-", "-V---V-", "PH---HP", "-CCCCC-", "CCCCCCC" },
        { "-------", "-------", "-------", "-------", "--CCC--", "-C---C-", "-V---V-", "PH---HP", "-CCCCC-", "CCCCCCC" },
        { "-------", "-------", "-------", "-------", "--CCC--", "-G---G-", "-C---C-", "PH---HP", "-CCCCC-", "CCCCCCC" },
        { "-------", "-------", "-------", "-------", "--CCC--", "-C---C-", "-V---V-", "PH---HP", "-CCCCC-", "CCCCCCC" },
        { "---P---", "---H---", "---H---", "---H---", "--GGG--", "-C---C-", "-V---V-", "PH---HP", "-CCCCC-", "CCCCCCC" },
        { " ----- ", " ----- ", " ----- ", " ----- ", " -CCC- ", " GCCCG ", " CCVCC ", " HCHCH ", " CCCCC ", " CCCCC " },
        { "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  ---  ", "  CCC  " }
    }),

    ORE_WASHER("oreWasher", RecipeMaps.oreWasherRecipes, 24, 32, 3, new String[][] {
        { "   -----------   ", "   -----------   ", "   -----------   ", "   -----------   ", "   -----------   ", "   ---CC~CC---   ", "   CCCCCCCCCCC   " },
        { " --------------- ", " --------------- ", " PPPPPP--------- ", " FVGGVF---PPPPPP ", " CCGGCC---FVGGVF ", " CCCCCCCCCCCGGCC ", " -CCCCCCCCCCCCC- " },
        { " ------CPC------ ", " ------FGF------ ", " --F---FMF------ ", " VWWWWVFGF--F--- ", " CCCCCCFGFVWWWWV ", " CCCCCCCCCCCCCCC ", " CCCCCCCCCCCCCCC " },
        { "---PPPPPPPPPP----", "---P--------P----", "---F----M---P----", "-VWWWWV-----F----", "-CCCCCC---VWWWWV-", "-CCCCCCCCCCCCCCC-", "CCCCCCCCCCCCCCCCC" },
        { "--------P--------", "-----------------", "---F----M--------", "-VWWWWV-----F----", "-CCCCCC---VWWWWV-", "CCCCCCCCCCCCCCCC-", "CCCCCCCCCCCCCCCCC" },
        { "---PPPPPPPPPP----", "---P--------P----", "---F----M---P----", "-VWWWWV-----F----", "-CCCCCC---VWWWWV-", "-CCCCCCCCCCCCCCC-", "CCCCCCCCCCCCCCCCC" },
        { " ------CPC------ ", " ------FGF------ ", " --F---FMF------ ", " VWWWWVFGF--F--- ", " CCCCCCFGFVWWWWV ", " CCCCCCCCCCCCCCC ", " CCCCCCCCCCCCCCC " },
        { " --------------- ", " --------------- ", " PPPPPP--------- ", " FVGGVF---PPPPPP ", " CCGGCC---FVGGVF ", " CCCCCCCCCCCGGCC ", " -CCCCCCCCCCCCC- " },
        { "   -----------   ", "   -----------   ", "   -----------   ", "   -----------   ", "   -----------   ", "   -----------   ", "   CCCCCCCCCCC   " }
    });
    // spotless:on

    public final String key;
    public final RecipeMap<?> recipeMap;
    public final int bronzeParallel;
    public final int steelParallel;
    public final int maxTier;
    public final String[][] shape;
    public final int width;
    public final int height;
    public final int depth;

    MTSteamMachineType(String key, RecipeMap<?> recipeMap, int bronzeParallel, int steelParallel, int maxTier,
        String[][] shape) {
        this.key = key;
        this.recipeMap = recipeMap;
        this.bronzeParallel = bronzeParallel;
        this.steelParallel = steelParallel;
        this.maxTier = maxTier;
        this.shape = shape;
        this.width = shape[0][0].length();
        this.height = shape[0].length;
        this.depth = shape.length;
    }
}
