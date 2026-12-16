package se.llbit.chunky.renderer.scene.io;

import org.junit.jupiter.api.Test;
import se.llbit.chunky.renderer.scene.Scene;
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
import static org.assertj.core.api.Assertions.fail;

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

  // Sky

  /** Renamed in #1502 ({@link Scene#SDF_VERSION} 9). */
  @Test
  void skymapModesAreRenamed() {
    assertThat(skyModeAfterUpgrade("SKYMAP_PANORAMIC"))
        .isEqualTo("SKYMAP_EQUIRECTANGULAR");
    assertThat(skyModeAfterUpgrade("SKYMAP_SPHERICAL"))
        .isEqualTo("SKYMAP_ANGULAR");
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

  private static String skyModeAfterUpgrade(String mode) {
    JsonObject scene = upgrade("{'sky': {'mode': '" + mode + "'}}");
    return scene.get("sky").object().get("mode").stringValue(null);
  }
}
