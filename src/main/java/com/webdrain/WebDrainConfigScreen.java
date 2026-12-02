package com.webdrain;

import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.SliderWidget;
import net.minecraft.text.Text;

import java.util.function.Consumer;

public class WebDrainConfigScreen extends Screen {
    private final Screen parent;

    public WebDrainConfigScreen(Screen parent) {
        super(Text.literal("Auto Web Drain"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        WebDrainConfig cfg = WebDrainConfig.INSTANCE;
        int x = this.width / 2 - 100;
        int y = Math.max(10, this.height / 4 - 28);

        addDrawableChild(ButtonWidget.builder(flowingText(cfg), b -> {
            cfg.webFlowingWater = !cfg.webFlowingWater;
            b.setMessage(flowingText(cfg));
        }).dimensions(x, y, 200, 20).build());

        addDrawableChild(ButtonWidget.builder(safeText(cfg), b -> {
            cfg.safeRadiusEnabled = !cfg.safeRadiusEnabled;
            b.setMessage(safeText(cfg));
        }).dimensions(x, y + 28, 200, 20).build());

        addDrawableChild(ButtonWidget.builder(hitWebText(cfg), b -> {
            cfg.hitWebEnabled = !cfg.hitWebEnabled;
            b.setMessage(hitWebText(cfg));
        }).dimensions(x, y + 56, 200, 20).build());

        addDrawableChild(new IntSlider(x, y + 84, 200, 20, "HitWeb chance %", 0, 100,
                cfg.hitWebChance, v -> cfg.hitWebChance = v));

        addDrawableChild(new IntSlider(x, y + 112, 200, 20, "Webs per round", 1, 16,
                cfg.placementsPerTick, v -> cfg.placementsPerTick = v));

        addDrawableChild(new IntSlider(x, y + 140, 200, 20, "Delay (ticks)", 0, 20,
                cfg.tickDelay, v -> cfg.tickDelay = v));

        addDrawableChild(ButtonWidget.builder(Text.literal("Done"), b -> close())
                .dimensions(x, y + 180, 200, 20).build());
    }

    private static Text flowingText(WebDrainConfig cfg) {
        return Text.literal("Web flowing water: " + (cfg.webFlowingWater ? "ON" : "OFF"));
    }

    private static Text safeText(WebDrainConfig cfg) {
        return Text.literal("Safe radius: " + (cfg.safeRadiusEnabled ? "ON" : "OFF"));
    }

    private static Text hitWebText(WebDrainConfig cfg) {
        return Text.literal("HitWeb: " + (cfg.hitWebEnabled ? "ON" : "OFF"));
    }

    @Override
    public void close() {
        WebDrainConfig.save();
        this.client.setScreen(parent);
    }

    private static class IntSlider extends SliderWidget {
        private final String label;
        private final int min, max;
        private final Consumer<Integer> setter;

        IntSlider(int x, int y, int w, int h, String label, int min, int max,
                  int initial, Consumer<Integer> setter) {
            super(x, y, w, h, Text.empty(), (double) (initial - min) / (max - min));
            this.label = label;
            this.min = min;
            this.max = max;
            this.setter = setter;
            updateMessage();
        }

        private int current() {
            return min + (int) Math.round(this.value * (max - min));
        }

        @Override
        protected void updateMessage() {
            setMessage(Text.literal(label + ": " + current()));
        }

        @Override
        protected void applyValue() {
            setter.accept(current());
        }
    }
}
