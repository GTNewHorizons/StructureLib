package com.gtnewhorizon.structurelib;

import java.io.File;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraftforge.common.config.ConfigCategory;
import net.minecraftforge.common.config.Configuration;
import net.minecraftforge.common.config.Property;

import org.apache.commons.lang3.tuple.Pair;

import com.google.common.collect.Iterables;
import com.google.common.collect.Lists;

import cpw.mods.fml.client.event.ConfigChangedEvent;
import cpw.mods.fml.common.FMLCommonHandler;
import cpw.mods.fml.common.eventhandler.SubscribeEvent;
import cpw.mods.fml.relauncher.FMLLaunchHandler;

public enum ConfigurationHandler {

    INSTANCE;

    private Configuration config;
    private int maxCoexistingHologram;
    private boolean removeCollidingHologram;
    private int hintLifespan;
    private int hintTransparency;
    private int autoPlaceBudget;
    private int autoPlaceInterval;
    private int previewRoundLimit;
    private int previewCacheEntries;
    private int previewCacheMegabytes;
    private float previewMeshBudgetMillis;
    private int observerGraceTicks;
    private int observerUnformedDelayTicks;
    private int observerUnformedCapTicks;
    private float observerCheckBudgetMillis;
    private int observerAuditCycleSeconds;
    private float observerAuditCapMillis;
    private Map<String, Pair<List<String>, List<String>>> registryOrders;

    ConfigurationHandler() {
        FMLCommonHandler.instance().bus().register(this);
    }

    void init(File f) {
        config = new Configuration(f, ConfigurationVersion.latest().getVersionMarker());
        ConfigurationVersion.migrateToLatest(config);
        loadConfig();
        setLanguageKeys();
    }

    private void setLanguageKeys() {
        for (String categoryName : config.getCategoryNames()) {
            ConfigCategory category = config.getCategory(categoryName);
            category.setLanguageKey("structurelib.config." + categoryName);
            for (Map.Entry<String, Property> entry : category.entrySet()) {
                entry.getValue().setLanguageKey(String.format("%s.%s", category.getLanguagekey(), entry.getKey()));
            }
        }
    }

    private void loadConfig() {
        maxCoexistingHologram = config.getInt(
                "maxCoexisting",
                "client.hologram",
                1,
                1,
                100,
                "An attempt will be made to prune old holograms when a new hologram is about to be projected");
        removeCollidingHologram = config.getBoolean(
                "removeColliding",
                "client.hologram",
                true,
                "An attempt will be made to remove an existing hologram if it collides with a new hologram.");
        hintLifespan = config.getInt(
                "hintLifespan",
                "client.hologram",
                400,
                1,
                20000,
                "Ticks before temporary icon hints disappear.");
        hintTransparency = config.getInt(
                "hintTransparency",
                "client.hologram",
                192,
                1,
                255,
                "Alpha value of temporary icon hints. Higher the value, the more \"ghostly\" they appear.");
        autoPlaceBudget = config.getInt(
                "autoPlaceBudget",
                "common.hologram",
                25,
                1,
                200,
                "Max number of elements can be placed in one round of auto place.\n"
                        + "As expected, server side settings will overrides client settings.\n"
                        + "Certain larger multi might increase these values beyond this configured value.");
        autoPlaceInterval = config.getInt(
                "autoPlaceInterval",
                "common.hologram",
                300,
                0,
                20000,
                "Unit: millisecond. Minimal interval between two auto place round.\n"
                        + "As expected, server side settings will overrides client settings.\n"
                        + "Note this relates to the wall clock, not in game ticks.\n"
                        + "Value smaller than default is likely to be perceived as no minimal interval whatsoever.");

        observerGraceTicks = config.getInt(
                "graceTicks",
                "common.observer",
                50,
                1,
                1200,
                "Ticks from the first change to a formed structure until it is checked again. It keeps running meanwhile.");
        observerUnformedDelayTicks = config.getInt(
                "unformedDelayTicks",
                "common.observer",
                10,
                1,
                200,
                "Ticks from the latest change to an unformed structure until it is checked.");
        observerUnformedCapTicks = config.getInt(
                "unformedCapTicks",
                "common.observer",
                50,
                1,
                1200,
                "The most ticks from the first change to an unformed structure until it is checked.");
        observerCheckBudgetMillis = config.getFloat(
                "checkBudget",
                "common.observer",
                5f,
                0f,
                50f,
                "Milliseconds per tick for structure checks. At least one check runs per tick.");

        observerAuditCycleSeconds = config.getInt(
                "auditCycleSeconds",
                "common.observer",
                60,
                1,
                3600,
                "Seconds in which the block audit reads every observed block once, to find changes no notification reported.");
        observerAuditCapMillis = config.getFloat(
                "auditCap",
                "common.observer",
                0.5f,
                0f,
                10f,
                "Milliseconds per tick the block audit may spend, across all dimensions.");

        previewRoundLimit = config.getInt(
                "roundLimit",
                "client.preview",
                256,
                1,
                4096,
                "Maximum number of survival-projector passes used to build one structure preview.");
        previewCacheEntries = config
                .getInt("cacheEntries", "client.preview", 32, 1, 1024, "Max structure previews kept in memory.");
        previewCacheMegabytes = config.getInt(
                "cacheMegabytes",
                "client.preview",
                48,
                1,
                4096,
                "Max memory in megabytes of the structure previews kept in memory.");
        previewMeshBudgetMillis = config.getFloat(
                "meshBudget",
                "client.preview",
                2f,
                0.1f,
                50f,
                "Milliseconds per frame spent turning structure previews into meshes.");

        loadRegistryOrder();

        saveConfig();
    }

    void loadRegistryOrder() {
        loadRegistryOrderImpl();
        setLanguageKeys();
        saveConfig();
    }

    private void loadRegistryOrderImpl() {
        registryOrders = new HashMap<>();
        for (Map.Entry<String, WeakReference<SortedRegistry<?>>> e : SortedRegistry.ALL_REGISTRIES.entrySet()) {
            SortedRegistry<?> r = e.getValue().get();
            if (r == null) continue;
            String category = "registries." + e.getKey();
            if (FMLLaunchHandler.side().isClient()) {
                // only meaningful on client, and would crash on server
                config.setCategoryConfigEntryClass(category, RegistryOrderEntry.class);
            }
            Property pOrder = config.get(
                    category,
                    "ordering",
                    Iterables.toArray(r.getCurrentOrdering(), String.class),
                    "stuff not in this list will be automatically available after all entries listed here in their natural order, unless explicitly disabled in disabled config below.");
            Property pDisable = config.get(category, "disabled", new String[0], "stuff in this list will be disabled");
            List<String> all = Lists.newArrayList(r.getCurrentOrdering());
            List<String> curVal = new ArrayList<>(Arrays.asList(pOrder.getStringList()));
            List<String> disabled = new ArrayList<>(Arrays.asList(pDisable.getStringList()));
            curVal.removeAll(disabled);
            all.removeAll(disabled);
            curVal.removeIf(s -> !all.remove(s));
            curVal.addAll(all);
            pOrder.set(curVal.toArray(new String[0]));
            registryOrders.put(e.getKey(), Pair.of(curVal, disabled));
        }
        saveConfig();
    }

    private void saveConfig() {
        if (config.hasChanged()) {
            config.save();
            config.load();
        }
    }

    @SubscribeEvent
    public void onConfigChange(ConfigChangedEvent.PostConfigChangedEvent e) {
        if (e.modID.equals(StructureLibAPI.MOD_ID)) {
            loadConfig();
        }
    }

    public int getPreviewRoundLimit() {
        return previewRoundLimit;
    }

    public int getPreviewCacheEntries() {
        return previewCacheEntries;
    }

    public int getPreviewCacheMegabytes() {
        return previewCacheMegabytes;
    }

    public float getPreviewMeshBudgetMillis() {
        return previewMeshBudgetMillis;
    }

    public int getMaxCoexistingHologram() {
        return maxCoexistingHologram;
    }

    public boolean isRemoveCollidingHologram() {
        return removeCollidingHologram;
    }

    public int getHintLifespan() {
        return hintLifespan;
    }

    public int getHintTransparency() {
        return hintTransparency;
    }

    public int getAutoPlaceBudget() {
        return autoPlaceBudget;
    }

    public int getAutoPlaceInterval() {
        return autoPlaceInterval;
    }

    public Pair<List<String>, List<String>> getRegistryOrder(String name) {
        return registryOrders.get(name);
    }

    Configuration getConfig() {
        return config;
    }

    public int getObserverGraceTicks() {
        return observerGraceTicks;
    }

    public int getObserverUnformedDelayTicks() {
        return observerUnformedDelayTicks;
    }

    public int getObserverUnformedCapTicks() {
        return observerUnformedCapTicks;
    }

    public float getObserverCheckBudgetMillis() {
        return observerCheckBudgetMillis;
    }

    public int getObserverAuditCycleSeconds() {
        return observerAuditCycleSeconds;
    }

    public float getObserverAuditCapMillis() {
        return observerAuditCapMillis;
    }
}
