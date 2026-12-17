package se.llbit.chunky.renderer.scene.io;

import org.junit.jupiter.api.Test;
import se.llbit.chunky.renderer.scene.Scene;
import se.llbit.json.JsonArray;
import se.llbit.json.JsonNumber;
import se.llbit.json.JsonObject;
import se.llbit.json.JsonParser;
import se.llbit.json.JsonValue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.fail;
import static org.assertj.core.api.Assertions.within;

/**
 * Tests give {@link SceneUpgrader} a scene JSON in an old format to be upgraded, or in the latest {@link Scene#SDF_VERSION} 10 format, which
 * must pass through unchanged.
 *
 * <p>The upgrader only ever sees scenes up to {@link Scene#SDF_VERSION} 10, so the tests only use fixed JSON, never JSON saved by the current
 * code, whose format may change.</p>
 */
class LegacySceneUpgraderTest {
  /** {@link Scene#SDF_VERSION} 10 must pass through unchanged. */
  @Test
  void sdf10SceneIsUnchanged() {
    JsonObject saved = readResource("sdf10-scene.json");
    JsonObject expected = saved.copy();

    assertThat(SceneUpgrader.upgradeLegacySceneJson(saved)).isEqualTo(expected);
  }

  /**
   * "Import settings" passes partial JSON from the settings export to the live scene, so anything
   * the upgrader adds to it overwrites the scene's current settings.
   */
  @Test
  void settingsExportIsUnchanged() {
    // What the default export (Fog, Water, Emitters, Sun and Sky) holds for an SDF 10 scene.
    String settings = "{'sky': {'mode': 'SIMULATED'}, 'transparentSky': false,"
      + " 'sun': {'drawTexture': true},"
      + " 'waterOpacity': 0.42, 'waterVisibility': 9.0, 'useCustomWaterColor': false,"
      + " 'emittersEnabled': false, 'emitterIntensity': 13.0}";
    assertThat(upgrade(settings)).isEqualTo(parse(settings));

    // Empty settings
    settings = "{}";
    assertThat(upgrade(settings)).isEqualTo(parse(settings));
  }

  // Entities

  @Test
  void latestSdf10EntitiesAreUnchanged() {
    JsonObject scene = upgrade("{'entities': [{'kind': 'painting'}, {'kind': 'sign'}],"
        + " 'actors': [{'kind': 'player'}]}");

    assertThat(kinds(scene, "entities")).containsExactly("painting", "sign");
    assertThat(kinds(scene, "actors")).containsExactly("player");
  }

  /** {@link Scene#SDF_VERSION} 6 and older stored players in the entities array and had no actors array. */
  @Test
  void playersInEntitiesMoveToActors() {
    JsonObject scene = upgrade("{'entities': [{'kind': 'painting'}, {'kind': 'player'}]}");

    assertThat(kinds(scene, "entities")).containsExactly("painting");
    assertThat(kinds(scene, "actors")).containsExactly("player");
  }

  /** Lecterns saved before #1376 ({@link Scene#SDF_VERSION} 10) embedded their book. Books are poseable, so should be in actors. */
  @Test
  void lecternBookBecomesSeparateActor() {
    JsonObject scene = upgrade("{'entities': [{'kind': 'lectern', 'book': {'kind': 'book'}}],"
        + " 'actors': [{'kind': 'player'}]}");

    assertThat(kinds(scene, "entities")).containsExactly("lectern");
    assertThat(kinds(scene, "actors")).containsExactly("player", "book");
    assertThat(find(scene, "lectern").get("book").isUnknown()).isTrue();
  }

  @Test
  void lecternWithoutBookIsUnchanged() {
    JsonObject scene = upgrade("{'entities': [{'kind': 'lectern'}], 'actors': []}");

    assertThat(allKinds(scene)).containsExactly("lectern");
  }

  /** Before #1376 ({@link Scene#SDF_VERSION} 10) lecterns with a book were poseable, so were saved in actors. */
  @Test
  void lecternWithBookInActorsIsSplit() {
    JsonObject scene = upgrade("{'entities': [], 'actors': [{'kind': 'lectern', 'book': {'kind': 'book'}}]}");

    assertThat(kinds(scene, "entities")).containsExactly("lectern");
    assertThat(kinds(scene, "actors")).containsExactly("book");
    assertThat(find(scene, "lectern").get("book").isUnknown()).isTrue();
  }

  /** Scenes loaded and resaved after #1376 ({@link Scene#SDF_VERSION} 10) could have players in entities alongside an actors array. */
  @Test
  void playerInEntitiesIsAppendedToExistingActors() {
    JsonObject scene = upgrade("{'entities': [{'kind': 'painting'}, {'kind': 'player'}],"
        + " 'actors': [{'kind': 'armor_stand'}]}");

    assertThat(kinds(scene, "entities")).containsExactly("painting");
    assertThat(kinds(scene, "actors")).containsExactly("armor_stand", "player");
  }

  /** Very old scenes could save entities that are now poseable (e.g. armor stands) in the entities array, with no actors array. */
  @Test
  void poseableEntityMovesToNewActorsArray() {
    JsonObject scene = upgrade("{'entities': [{'kind': 'armor_stand'}, {'kind': 'sign'}]}");

    assertThat(kinds(scene, "entities")).containsExactly("sign");
    assertThat(kinds(scene, "actors")).containsExactly("armor_stand");
  }

  @Test
  void nonPoseableEntitiesStayInEntities() {
    JsonObject scene = upgrade("{'entities': [{'kind': 'painting'}, {'kind': 'lectern'}, {'kind': 'campfire'},"
        + " {'kind': 'standing_banner'}], 'actors': []}");

    assertThat(kinds(scene, "entities")).containsExactly("painting", "lectern", "campfire", "standing_banner");
    assertThat(kinds(scene, "actors")).isEmpty();
  }

  /** Beacon beams are actors. Before #1784 ({@link Scene#SDF_VERSION} 9) their color was a packed int. */
  @Test
  void beaconBeamIntcolorBecomesRgb() {
    JsonObject scene = upgrade("{'entities': [], 'actors': [{'kind': 'beaconBeam',"
        + " 'beamMaterials': {'0': {'color': 16711680}}}]}");

    JsonValue color = find(scene, "beaconBeam")
        .get("beamMaterials").object()
        .get("0").object()
        .get("color");
    assertThat(color).isNotInstanceOf(JsonNumber.class);
    assertColor(color, 1, 0, 0);
  }

  /** The SDF 10 output must not depend on the setting that makes current scenes save colors as hex. */
  @Test
  void upgradedColorIgnoresColorSerializationFormat() {
    String previous = System.setProperty("chunky.colorSerializationFormat", "hex");
    try {
      JsonObject scene = upgrade("{'entities': [], 'actors': [{'kind': 'beaconBeam',"
          + " 'beamMaterials': {'0': {'color': 16711680}}}]}");

      assertColor(find(scene, "beaconBeam")
          .get("beamMaterials").object()
          .get("0").object()
          .get("color"), 1, 0, 0);
    } finally {
      if (previous == null) {
        System.clearProperty("chunky.colorSerializationFormat");
      } else {
        System.setProperty("chunky.colorSerializationFormat", previous);
      }
    }
  }

  /** The beacon color in {@link Scene#SDF_VERSION} 10, and its key order, must be left alone. */
  @Test
  void latestSdf10BeaconBeamIsUnchanged() {
    String scene = "{'entities': [{'kind': 'lectern'}], 'actors': [{'kind': 'beaconBeam',"
        + " 'beamMaterials': {'0': {'ior': 1.0, 'color': {'red': 1.0, 'green': 0.0, 'blue': 0.0},"
        + " 'metalness': 0.0}}}]}";

    assertThat(upgrade(scene)).isEqualTo(parse(scene));
  }

  // Camera

  /** Old {@link Scene#SDF_VERSION versions} (2) saved both dof and infDof, and infDof took priority. */
  @Test
  void infDofBecomesInfiniteDof() {
    JsonObject scene = upgrade("{'camera': {'dof': 8.0, 'infDof': true}}");

    assertThat(scene.get("camera")).isEqualTo(parse("{'dof': 'Infinity'}"));
  }

  @Test
  void infDofFalseKeepsDof() {
    JsonObject scene = upgrade("{'camera': {'dof': 8.0, 'infDof': false}}");

    assertThat(scene.get("camera")).isEqualTo(parse("{'dof': 8.0}"));
  }

  // World

  /** Before #1870 ({@link Scene#SDF_VERSION} 10) the dimension was saved as a numeric id. */
  @Test
  void dimensionIdBecomesNamespacedName() {
    assertThat(dimensionAfterUpgrade("-1")).isEqualTo("minecraft:the_nether");
    assertThat(dimensionAfterUpgrade("0")).isEqualTo("minecraft:overworld");
    assertThat(dimensionAfterUpgrade("1")).isEqualTo("minecraft:the_end");
    assertThat(dimensionAfterUpgrade("'minecraft:the_end'")).isEqualTo("minecraft:the_end");
  }

  // Water

  /** Before #863 ({@link Scene#SDF_VERSION} 9) the water plane was on whenever waterHeight was above 0. */
  @Test
  void waterHeightBecomesWaterWorldSettings() {
    JsonObject scene = upgrade("{'waterHeight': 64.0}");

    assertThat(scene.get("waterHeight").isUnknown()).isTrue();
    assertThat(scene.get("waterWorldEnabled").boolValue(false)).isTrue();
    assertThat(scene.get("waterWorldHeight").doubleValue(0)).isEqualTo(64.0);
    assertThat(scene.get("waterWorldHeightOffsetEnabled").boolValue(false)).isTrue();
    assertThat(scene.get("waterWorldClipEnabled").boolValue(false)).isTrue();
  }

  @Test
  void zeroWaterHeightDisablesWaterWorld() {
    JsonObject scene = upgrade("{'waterHeight': 0.0}");

    assertThat(scene.get("waterWorldEnabled").boolValue(true)).isFalse();
  }

  @Test
  void stillWaterOverridesWaterShader() {
    JsonObject scene = upgrade("{'stillWater': true, 'waterShader': 'SIMPLEX'}");

    assertThat(scene.get("waterShadingStrategy").stringValue(null))
        .isEqualTo("STILL");
    assertThat(scene.get("stillWater").isUnknown()).isTrue();
    assertThat(scene.get("waterShader").isUnknown()).isTrue();
  }

  @Test
  void waterWithoutShaderBecomesTiledNormalMap() {
    JsonObject scene = upgrade("{'stillWater': false}");

    assertThat(scene.get("waterShadingStrategy").stringValue(null))
        .isEqualTo("TILED_NORMALMAP");
  }

  @Test
  void stillWaterWithoutShaderBecomesStill() {
    JsonObject scene = upgrade("{'stillWater': true}");

    assertThat(scene.get("waterShadingStrategy").stringValue(null))
        .isEqualTo("STILL");
  }

  @Test
  void legacyWaterShaderBecomesTiledNormalMap() {
    JsonObject scene = upgrade("{'stillWater': false, 'waterShader': 'LEGACY'}");

    assertThat(scene.get("waterShadingStrategy").stringValue(null))
        .isEqualTo("TILED_NORMALMAP");
  }

  // Sun

  /**
   * Before #1215 ({@link Scene#SDF_VERSION} 9) sunEnabled controlled sun sampling and sun.drawTexture controlled
   * whether the sun was drawn.
   */
  @Test
  void hiddenSunKeepsDrawTexture() {
    JsonObject scene = upgrade("{'sunEnabled': true, 'sun': {'drawTexture': false}}");

    assertThat(scene.get("sunSamplingStrategy").stringValue(null))
        .isEqualTo("FAST");
    assertThat(scene.get("sun").object().get("drawTexture").boolValue(true)).isFalse();
    assertThat(scene.get("sunEnabled").isUnknown()).isTrue();
  }

  @Test
  void drawnSunWithoutSamplingBecomesNonLuminous() {
    JsonObject scene = upgrade("{'sunEnabled': false, 'sun': {'drawTexture': true}}");

    assertThat(scene.get("sunSamplingStrategy").stringValue(null))
        .isEqualTo("NON_LUMINOUS");
  }

  /** A disabled sun gave no light, whether or not it was drawn. */
  @Test
  void hiddenSunWithoutSamplingBecomesNonLuminous() {
    JsonObject scene = upgrade("{'sunEnabled': false, 'sun': {'drawTexture': false}}");

    assertThat(scene.get("sunSamplingStrategy").stringValue(null))
        .isEqualTo("NON_LUMINOUS");
    assertThat(scene.get("sun").object().get("drawTexture").boolValue(true)).isFalse();
  }

  /** Before sun.drawTexture (780b40f4b, {@link Scene#SDF_VERSION} 9) a disabled sun gave no light and was not drawn. */
  @Test
  void sunDisabledBeforeDrawTextureIsHidden() {
    JsonObject scene = upgrade("{'sunEnabled': false, 'sun': {'altitude': 1.0}}");

    assertThat(scene.get("sunSamplingStrategy").stringValue(null))
        .isEqualTo("NON_LUMINOUS");
    assertThat(scene.get("sun").object().get("drawTexture").boolValue(true)).isFalse();
    assertThat(scene.get("sun").object().get("altitude").doubleValue(0)).isEqualTo(1.0);
    assertThat(scene.get("sunEnabled").isUnknown()).isTrue();
  }

  @Test
  void sunEnabledBeforeDrawTextureIsDrawn() {
    JsonObject scene = upgrade("{'sunEnabled': true, 'sun': {}}");

    assertThat(scene.get("sunSamplingStrategy").stringValue(null))
        .isEqualTo("FAST");
    assertThat(scene.get("sun").object().get("drawTexture").boolValue(false)).isTrue();
  }

  // Fog

  @Test
  void sdf10FogIsUnchanged() {
    String fog = "{'mode': 'LAYERED', 'uniformDensity': 0.5, 'skyFogDensity': 2.0,"
        + " 'layers': [{'y': 70.0, 'breadth': 5.0, 'density': 1.0}],"
        + " 'color': {'red': 0.2, 'green': 0.3, 'blue': 0.9}, 'fastFog': false}";

    JsonObject scene = upgrade("{'fog': " + fog + "}");

    assertThat(scene.get("fog")).isEqualTo(parse(fog));
  }

  /**
   * Before #1428 ({@link Scene#SDF_VERSION} 9) the fog settings were top-level keys, and fog was on whenever the
   * density was above 0.
   */
  @Test
  void topLevelFogKeysBecomeFogObject() {
    JsonObject scene = upgrade("{'fogDensity': 0.3, 'skyFogDensity': 2.0, 'fastFog': false,"
        + " 'fogColor': {'red': 1.0, 'green': 0.0, 'blue': 0.0}}");

    JsonObject fog = scene.get("fog").object();
    assertThat(fog.get("mode").stringValue(null)).isEqualTo("UNIFORM");
    assertThat(fog.get("uniformDensity").doubleValue(0)).isEqualTo(0.3);
    assertThat(fog.get("skyFogDensity").doubleValue(0)).isEqualTo(2.0);
    assertThat(fog.get("fastFog").boolValue(true)).isFalse();
    assertThat(fog.get("layers").array().isEmpty()).isTrue();
    assertColor(fog.get("color"), 1, 0, 0);
    for (String key : new String[] {"fogDensity", "skyFogDensity", "fastFog", "fogColor"}) {
      assertThat(scene.get(key).isUnknown()).as(key).isTrue();
    }
  }

  @Test
  void zeroFogDensityMeansNoFog() {
    JsonObject scene = upgrade("{'fogDensity': 0.0}");

    assertThat(scene.get("fog").object().get("mode").stringValue(null))
        .isEqualTo("NONE");
  }

  // Sky

  /** Before #1784 ({@link Scene#SDF_VERSION} 9) gradient stops saved their color as a hex string. */
  @Test
  void gradientHexBecomesRgb() {
    JsonObject scene = upgrade("{'sky': {'gradient': [{'rgb': 'ff8000', 'pos': 0.0}]}}");

    JsonObject stop = scene.get("sky").object().get("gradient").array().get(0).object();
    assertThat(stop.get("rgb").isUnknown()).isTrue();
    assertColor(stop.get("color"), 1, 128 / 255.0, 0);
  }

  @Test
  void malformedGradientDoesNotThrow() {
    assertThatCode(() -> upgrade("{'sky': {'gradient': [{'rgb': 'zz', 'pos': 0.0}]}}"))
        .doesNotThrowAnyException();
  }

  /**
   * A stop whose color can't be parsed keeps its malformed value, so the sky still fails to parse it and skips the stop,
   * as it did before the upgrader existed.
   * <p>
   * The upgrader is not responsible for fixing these issues.
   */
  @Test
  void malformedGradientColourIsKept() {
    JsonObject scene = upgrade("{'sky': {'gradient': [{'rgb': '000000', 'pos': 0.0},"
        + " {'rgb': 'zz', 'pos': 0.5}, {'rgb': 'ffffff', 'pos': 1.0}]}}");

    JsonArray gradient = scene.get("sky").object().get("gradient").array();
    assertColor(gradient.get(0).object().get("color"), 0, 0, 0);
    assertThat(gradient.get(1).object().get("color").stringValue(null)).isEqualTo("zz");
    assertColor(gradient.get(2).object().get("color"), 1, 1, 1);
  }

  /** Renamed in #1502 ({@link Scene#SDF_VERSION} 9). */
  @Test
  void skymapModesAreRenamed() {
    assertThat(skyModeAfterUpgrade("SKYMAP_PANORAMIC"))
        .isEqualTo("SKYMAP_EQUIRECTANGULAR");
    assertThat(skyModeAfterUpgrade("SKYMAP_SPHERICAL"))
        .isEqualTo("SKYMAP_ANGULAR");
  }

  /** The black sky mode was removed in #1784. */
  @Test
  void blackSkyBecomesBlackSolidColor() {
    JsonObject sky = upgrade("{'sky': {'mode': 'BLACK',"
        + " 'color': {'red': 1.0, 'green': 1.0, 'blue': 1.0}}}").get("sky").object();

    assertThat(sky.get("mode").stringValue(null)).isEqualTo("SOLID_COLOR");
    assertColor(sky.get("color"), 0, 0, 0);
  }

  /** Renamed in {@link Scene#SDF_VERSION} 2. */
  @Test
  void skymapFileNameBecomesSkymap() {
    JsonObject sky = upgrade("{'sky': {'skymapFileName': 'sky.png'}}").get("sky").object();

    assertThat(sky.get("skymap").stringValue(null)).isEqualTo("sky.png");
    assertThat(sky.get("skymapFileName").isUnknown()).isTrue();
  }

  // Helpers

  /** Parses JSON with single quotes so they are readable. */
  private static JsonObject parse(String json) {
    byte[] bytes = json.replace('\'', '"').getBytes(StandardCharsets.UTF_8);
    try (JsonParser parser = new JsonParser(new ByteArrayInputStream(bytes))) {
      return parser.parse().object();
    } catch (IOException | JsonParser.SyntaxError e) {
      throw new AssertionError("Invalid JSON in test: " + json, e);
    }
  }

  /** Reads a JSON file saved next to this class in the test resources. */
  private static JsonObject readResource(String name) {
    try (InputStream in = LegacySceneUpgraderTest.class.getResourceAsStream(name)) {
      if (in == null) {
        return fail("Missing test resource " + name);
      }
      try (JsonParser parser = new JsonParser(in)) {
        return parser.parse().object();
      }
    } catch (IOException | JsonParser.SyntaxError e) {
      throw new AssertionError("Could not read test resource " + name, e);
    }
  }

  private static JsonObject upgrade(String json) {
    return SceneUpgrader.upgradeLegacySceneJson(parse(json));
  }

  private static List<String> kinds(JsonObject scene, String array) {
    List<String> kinds = new ArrayList<>();
    for (JsonValue entity : scene.get(array).array()) {
      kinds.add(entity.object().get("kind").stringValue(""));
    }
    return kinds;
  }

  /** Return all entity kinds in both lists, to make tests easier to read/write */
  private static List<String> allKinds(JsonObject scene) {
    List<String> kinds = kinds(scene, "entities");
    kinds.addAll(kinds(scene, "actors"));
    return kinds;
  }

  private static JsonObject find(JsonObject scene, String kind) {
    for (String array : new String[] {"entities", "actors"}) {
      for (JsonValue entity : scene.get(array).array()) {
        if (entity.object().get("kind").stringValue("").equals(kind)) {
          return entity.object();
        }
      }
    }
    return fail("No " + kind + " entity in " + scene);
  }

  private static String dimensionAfterUpgrade(String dimension) {
    JsonObject scene = upgrade("{'world': {'path': 'world', 'dimension': " + dimension + "}}");
    return scene.get("world").object().get("dimension").stringValue(null);
  }

  private static String skyModeAfterUpgrade(String mode) {
    JsonObject scene = upgrade("{'sky': {'mode': '" + mode + "'}}");
    return scene.get("sky").object().get("mode").stringValue(null);
  }

  /** Checks the color is in the SDF 10 object format, comparing the components with a tolerance. */
  private static void assertColor(JsonValue json, double red, double green, double blue) {
    assertThat(json.isObject()).as("color is an object: " + json).isTrue();
    JsonObject color = json.object();
    assertThat(color.get("red").doubleValue(Double.NaN)).as("red").isCloseTo(red, within(1e-6));
    assertThat(color.get("green").doubleValue(Double.NaN)).as("green").isCloseTo(green, within(1e-6));
    assertThat(color.get("blue").doubleValue(Double.NaN)).as("blue").isCloseTo(blue, within(1e-6));
  }
}
