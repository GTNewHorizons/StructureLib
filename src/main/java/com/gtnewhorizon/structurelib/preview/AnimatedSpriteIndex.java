package com.gtnewhorizon.structurelib.preview;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureMap;

import cpw.mods.fml.relauncher.ReflectionHelper;
import cpw.mods.fml.relauncher.Side;
import cpw.mods.fml.relauncher.SideOnly;

/**
 * The animated sprites of the block atlas, bucketed on a grid of texture coordinates so a quad's sprite is found
 * without testing every animated sprite. Built on first use after each stitch.
 */
@SideOnly(Side.CLIENT)
final class AnimatedSpriteIndex {

    private static final int GRID = 64;
    private static final Field ANIMATED_SPRITES = ReflectionHelper
            .findField(TextureMap.class, "listAnimatedSprites", "field_94258_i");

    @Nullable
    private static List<TextureAtlasSprite>[] cells;
    private static boolean empty;

    private AnimatedSpriteIndex() {}

    static void clear() {
        cells = null;
    }

    /**
     * Whether the block atlas has no animated sprites.
     */
    static boolean isEmpty() {
        if (cells == null) build();
        return empty;
    }

    /**
     * The animated sprite whose area holds {@code u v}, or null if none does.
     */
    @Nullable
    static TextureAtlasSprite find(float u, float v) {
        if (cells == null) build();
        List<TextureAtlasSprite> cell = cells[cellOf(u) * GRID + cellOf(v)];
        if (cell == null) return null;
        for (TextureAtlasSprite sprite : cell) {
            if (u >= sprite.getMinU() && u <= sprite.getMaxU() && v >= sprite.getMinV() && v <= sprite.getMaxV())
                return sprite;
        }
        return null;
    }

    private static int cellOf(float uv) {
        return Math.min(Math.max((int) (uv * GRID), 0), GRID - 1);
    }

    @SuppressWarnings("unchecked")
    private static void build() {
        List<TextureAtlasSprite> sprites;
        try {
            sprites = (List<TextureAtlasSprite>) ANIMATED_SPRITES.get(Minecraft.getMinecraft().getTextureMapBlocks());
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
        List<TextureAtlasSprite>[] grid = new List[GRID * GRID];
        for (TextureAtlasSprite sprite : sprites) {
            for (int u = cellOf(sprite.getMinU()); u <= cellOf(sprite.getMaxU()); u++) {
                for (int v = cellOf(sprite.getMinV()); v <= cellOf(sprite.getMaxV()); v++) {
                    if (grid[u * GRID + v] == null) grid[u * GRID + v] = new ArrayList<>(1);
                    grid[u * GRID + v].add(sprite);
                }
            }
        }
        empty = sprites.isEmpty();
        cells = grid;
    }
}
