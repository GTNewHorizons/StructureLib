package com.gtnewhorizon.structurelib.structure;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.util.Arrays;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.world.World;

import com.gtnewhorizon.structurelib.observer.CellState;

/**
 * Matchers for StructureLib's own elements, for use by other elements that accept the same cells.
 */
public final class CellMatchers {

    /**
     * Air, including air-like blocks.
     */
    public static final ICellMatcher AIR = (state, probe) -> state.has(CellState.AIR) ? 0 : ICellMatcher.FAIL;
    /**
     * Anything but air.
     */
    public static final ICellMatcher NOT_AIR = (state, probe) -> state.has(CellState.AIR) ? ICellMatcher.FAIL : 0;

    /**
     * Whether a block class overrides {@link Block#getDamageValue}. Found by method lookup where possible, as
     * {@code getDeclaredMethods} loads the types of every method and fails on a server for blocks whose methods name
     * client-only classes. Non-public classes, which the lookup cannot reach, are scanned, and a failed scan counts as
     * overriding.
     */
    private static final ClassValue<Boolean> DAMAGE_VALUE_OVERRIDES = new ClassValue<Boolean>() {

        @Override
        protected Boolean computeValue(Class<?> type) {
            Class<?> declarer = damageValueDeclarer(type);
            if (declarer != null) return declarer != Block.class;
            try {
                return scanForOverride(type);
            } catch (LinkageError e) {
                return true;
            }
        }
    };
    private static final MethodHandles.Lookup LOOKUP = MethodHandles.publicLookup();
    private static final Class<?>[] DAMAGE_VALUE_PARAMETERS = { World.class, int.class, int.class, int.class };
    private static final MethodType DAMAGE_VALUE_TYPE = MethodType.methodType(int.class, DAMAGE_VALUE_PARAMETERS);
    private static final String DAMAGE_VALUE_NAME = damageValueName();

    private CellMatchers() {}

    /**
     * {@code block} with a {@link Block#getDamageValue} of {@code meta}, or null if {@code block} overrides
     * {@link Block#getDamageValue}.
     */
    @Nullable
    public static ICellMatcher ofBlock(Block block, int meta) {
        if (overridesDamageValue(block.getClass())) return null;
        return (state, probe) -> state.block() == block && block.damageDropped(state.meta()) == meta ? 0
                : ICellMatcher.FAIL;
    }

    private static boolean overridesDamageValue(Class<?> type) {
        return DAMAGE_VALUE_OVERRIDES.get(type);
    }

    private static String damageValueName() {
        try {
            LOOKUP.findVirtual(Block.class, "getDamageValue", DAMAGE_VALUE_TYPE);
            return "getDamageValue";
        } catch (ReflectiveOperationException e) {
            return "func_149643_k";
        }
    }

    @Nullable
    private static Class<?> damageValueDeclarer(Class<?> type) {
        try {
            return LOOKUP.revealDirect(LOOKUP.findVirtual(type, DAMAGE_VALUE_NAME, DAMAGE_VALUE_TYPE))
                    .getDeclaringClass();
        } catch (ReflectiveOperationException | IllegalArgumentException e) {
            return null;
        }
    }

    private static boolean scanForOverride(Class<?> type) {
        for (Class<?> c = type; c != Block.class && c != null; c = c.getSuperclass()) {
            for (Method method : c.getDeclaredMethods()) {
                if (method.getName().equals(DAMAGE_VALUE_NAME)
                        && Arrays.equals(method.getParameterTypes(), DAMAGE_VALUE_PARAMETERS))
                    return true;
            }
        }
        return false;
    }

    /**
     * {@code block} with any metadata.
     */
    public static ICellMatcher ofBlockAnyMeta(Block block) {
        return (state, probe) -> state.block() == block ? 0 : ICellMatcher.FAIL;
    }

    /**
     * The first of {@code alternatives} that matches, or null if any alternative is null or has a probe, or the
     * combined keys exceed an int. Two captures share a key only when the same alternative matches both with the same
     * key.
     */
    @Nullable
    public static ICellMatcher chain(ICellMatcher[] alternatives) {
        int count = alternatives.length;
        long bound = 1;
        for (ICellMatcher alternative : alternatives) {
            if (alternative == null || alternative.hasProbe()) return null;
            bound = Math.max(bound, (long) alternative.keyBound() * count);
        }
        if (bound > Integer.MAX_VALUE) return null;
        int keyBound = (int) bound;
        return new ICellMatcher() {

            @Override
            public int match(CellState state, int probe) {
                for (int i = 0; i < count; i++) {
                    int key = alternatives[i].match(state, 0);
                    if (key != FAIL) return key * count + i;
                }
                return FAIL;
            }

            @Override
            public int keyBound() {
                return keyBound;
            }
        };
    }
}
