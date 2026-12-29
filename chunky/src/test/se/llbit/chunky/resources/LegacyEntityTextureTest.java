package se.llbit.chunky.resources;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import se.llbit.chunky.resources.texturepack.BedTexture;
import se.llbit.chunky.resources.texturepack.SignTexture;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LegacyEntityTextureTest {
  private static final int MARKER = 0xff336699;

  @TempDir Path pack;

  @ParameterizedTest
  @ValueSource(ints = {32, 64, 128})
  void loadsLegacyAtlases(int width) throws IOException {
    writeAtlas("signs/oak", width, width / 2, 2, 2);
    writeAtlas("signs/hanging/oak", width, width / 2, 4, 0);
    writeAtlas("bed/red", width, width, 6, 6);

    Texture sign = new Texture();
    Texture hangingSign = new Texture();
    BedTexture.Textures bed = new BedTexture.Textures();
    try (LayeredResourcePacks packs = new LayeredResourcePacks()) {
      packs.addResourcePack(pack.toFile());
      assertTrue(SignTexture.createSignTextureLoader("oak", sign).load(packs));
      assertTrue(SignTexture.createHangingSignTextureLoader("oak", hangingSign).load(packs));
      assertTrue(BedTexture.createTextureLoader("red", bed).load(packs));
    }

    int scale = Math.max(1, width / 64);
    assertEquals(1f, sign.getColor(0, 2 * scale)[3]);
    assertEquals(1f, hangingSign.getColor(0, 0)[3]);
    assertEquals(1f, bed.headUp.getColor(0, 0)[3]);
    assertEquals(32 * scale, sign.getWidth());
    assertEquals(32 * scale, hangingSign.getWidth());
    assertEquals(16 * scale, bed.headUp.getWidth());
    assertEquals(MARKER, sign.getBitmap().getPixel(0, 2 * scale));
    assertEquals(MARKER, hangingSign.getBitmap().getPixel(0, 0));
    assertEquals(MARKER, bed.headUp.getBitmap().getPixel(0, 0));
  }

  private void writeAtlas(String name, int width, int height, int x, int y) throws IOException {
    Path file = pack.resolve("assets/minecraft/textures/entity/" + name + ".png");
    Files.createDirectories(file.getParent());
    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    image.setRGB(x * width / 64, y * width / 64, MARKER);
    ImageIO.write(image, "png", file.toFile());
  }
}
