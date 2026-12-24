package com.gtnewhorizon.structurelib.core;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.gtnewhorizon.gtnhmixins.IEarlyMixinLoader;

import cpw.mods.fml.relauncher.FMLLaunchHandler;
import cpw.mods.fml.relauncher.IFMLLoadingPlugin;
import cpw.mods.fml.relauncher.Side;

@IFMLLoadingPlugin.MCVersion("1.7.10")
public class StructureLibCore implements IFMLLoadingPlugin, IEarlyMixinLoader {

    public static final String TRACE_BYPASS_WRITES_PROPERTY = "structurelib.traceBypassWrites";
    public static final String TRACE_STRUCTURE_READS_PROPERTY = "structurelib.traceStructureReads";

    @Override
    public String[] getASMTransformerClass() {
        return null;
    }

    @Override
    public String getModContainerClass() {
        return null;
    }

    @Override
    public String getSetupClass() {
        return null;
    }

    @Override
    public void injectData(Map<String, Object> data) {

    }

    @Override
    public String getAccessTransformerClass() {
        return null;
    }

    @Override
    public String getMixinConfig() {
        return "mixins.structurelib.early.json";
    }

    @Override
    public List<String> getMixins(Set<String> loadedCoreMods) {
        List<String> mixins = new ArrayList<>(
                Arrays.asList(
                        "blockChangeNotifier.MixinForgeHooks",
                        "blockChangeNotifier.MixinWorld",
                        "observer.MixinWorld_Observer"));
        if (FMLLaunchHandler.side() == Side.CLIENT) {
            mixins.add("MixinGuiContainer_PickChannel");
        }
        if (Boolean.getBoolean(TRACE_BYPASS_WRITES_PROPERTY)) {
            mixins.add("observer.MixinExtendedBlockStorage_BypassTracer");
            mixins.add("observer.MixinWorld_BypassTracer");
            mixins.add("observer.MixinChunkProviderServer_BypassTracer");
        }
        if (Boolean.getBoolean(TRACE_STRUCTURE_READS_PROPERTY)) {
            mixins.add("observer.MixinWorld_ReadTracer");
            mixins.add("observer.MixinChunkProviderServer_ReadTracer");
        }
        return mixins;
    }
}
