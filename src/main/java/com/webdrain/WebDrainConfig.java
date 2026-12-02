package com.webdrain;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;

public class WebDrainConfig {
    public boolean webFlowingWater = false;
    public boolean safeRadiusEnabled = true;
    public boolean hitWebEnabled = false;
    public int hitWebChance = 100; // 0-100 percent
    public int placementsPerTick = 4;
    public int tickDelay = 0;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = FabricLoader.getInstance().getConfigDir().resolve("webdrain.json");
    public static final WebDrainConfig INSTANCE = load();

    private static WebDrainConfig load() {
        try {
            if (Files.exists(PATH)) {
                WebDrainConfig c = GSON.fromJson(Files.readString(PATH), WebDrainConfig.class);
                if (c != null) return c;
            }
        } catch (Exception ignored) {}
        return new WebDrainConfig();
    }

    public static void save() {
        try {
            Files.writeString(PATH, GSON.toJson(INSTANCE));
        } catch (Exception ignored) {}
    }
}
