package com.gtnewhorizon.structurelib.structure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

import net.minecraft.block.Block;
import net.minecraft.block.material.Material;
import net.minecraft.world.World;

import org.junit.jupiter.api.Test;

import com.gtnewhorizon.structurelib.observer.CellState;

class CellMatchersTest {

    private static final Block STONE = new Block(Material.rock) {

        @Override
        public int damageDropped(int meta) {
            return meta;
        }
    };
    private static final Block GLASS = new Block(Material.glass) {};

    private static CellState state(Block block, int meta, byte flags) {
        CellState state = new CellState();
        state.set(block, meta, 0, flags);
        return state;
    }

    @Test
    void chainKeysTellAlternativesApart() {
        ICellMatcher chain = CellMatchers
                .chain(new ICellMatcher[] { CellMatchers.ofBlock(STONE, 0), CellMatchers.ofBlockAnyMeta(GLASS) });
        int stone = chain.match(state(STONE, 0, (byte) 0), 0);
        int glass = chain.match(state(GLASS, 3, (byte) 0), 0);
        assertNotEquals(ICellMatcher.FAIL, stone);
        assertNotEquals(ICellMatcher.FAIL, glass);
        assertNotEquals(stone, glass);
        assertEquals(glass, chain.match(state(GLASS, 5, (byte) 0), 0));
        assertEquals(ICellMatcher.FAIL, chain.match(state(STONE, 1, (byte) 0), 0));
    }

    @Test
    void aBlockOverridingTheDamageValueHasNoMatcher() {
        assertNull(CellMatchers.ofBlock(new BlockWithDamageValue(), 0));
    }

    @Test
    void aBlockWhoseMethodsNameMissingClassesIsMatched() throws ReflectiveOperationException {
        Class<?> type = new HidingLoader().loadClass(BlockNamingMissingClass.class.getName());
        assertThrows(NoClassDefFoundError.class, type::getDeclaredMethods);
        assertNotNull(CellMatchers.ofBlock((Block) type.getConstructor().newInstance(), 0));
    }

    public static class BlockWithDamageValue extends Block {

        public BlockWithDamageValue() {
            super(Material.rock);
        }

        @Override
        public int getDamageValue(World world, int x, int y, int z) {
            return 0;
        }
    }

    public static class BlockNamingMissingClass extends Block {

        public BlockNamingMissingClass() {
            super(Material.rock);
        }

        public void use(MissingClass missing) {}
    }

    public static class MissingClass {
    }

    /**
     * Loads {@link BlockNamingMissingClass} itself and refuses {@link MissingClass}, as a server refuses client-only
     * classes.
     */
    private static class HidingLoader extends ClassLoader {

        HidingLoader() {
            super(CellMatchersTest.class.getClassLoader());
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (name.equals(MissingClass.class.getName())) throw new ClassNotFoundException(name);
            if (!name.equals(BlockNamingMissingClass.class.getName())) return super.loadClass(name, resolve);
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded != null) return loaded;
                try (InputStream in = getParent().getResourceAsStream(name.replace('.', '/') + ".class")) {
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    byte[] buffer = new byte[4096];
                    for (int read; (read = in.read(buffer)) != -1;) bytes.write(buffer, 0, read);
                    return defineClass(name, bytes.toByteArray(), 0, bytes.size());
                } catch (IOException e) {
                    throw new ClassNotFoundException(name, e);
                }
            }
        }
    }
}
