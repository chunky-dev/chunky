package se.llbit.chunky.world;

import org.junit.jupiter.api.Test;
import se.llbit.chunky.chunk.BlockPalette;
import se.llbit.chunky.chunk.GenericChunkData;
import se.llbit.chunky.map.SurfaceLayer;
import se.llbit.chunky.world.biome.ArrayBiomePalette;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class MapClippingTest {
  private final BlockPalette palette = new BlockPalette();
  private final GenericChunkData data = new GenericChunkData();
  private final int[] heights = new int[Chunk.X_MAX * Chunk.Z_MAX];

  @Test
  void surfaceExcludesUpperBound() {
    data.setBlockAt(0, 6, 0, palette.stoneId);
    data.setBlockAt(1, 5, 0, palette.stoneId);
    heights[0] = 7;
    heights[1] = 6;

    SurfaceLayer layer = new SurfaceLayer(Dimension.Identifier.OVERWORLD, data, palette,
        new ArrayBiomePalette(), 0, 6, heights);

    assertEquals(layer.colorAt(2, 0), layer.colorAt(0, 0));
    assertNotEquals(layer.colorAt(2, 0), layer.colorAt(1, 0));
  }

  @Test
  void topographyExcludesUpperBound() {
    data.setBlockAt(0, 6, 0, palette.stoneId);
    data.setBlockAt(0, 5, 0, palette.stoneId);
    heights[0] = 7;
    Heightmap map = new Heightmap();

    Chunk.updateHeightmap(map, ChunkPosition.get(0, 0), data, heights, palette, 6);

    assertEquals(5, map.get(0, 0));

    Chunk.updateHeightmap(map, ChunkPosition.get(0, 0), data, heights, palette, 1);
    assertEquals(0, map.get(0, 0));
  }
}
