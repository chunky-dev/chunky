package se.llbit.chunky.renderer.scene.io;

import se.llbit.chunky.renderer.scene.Scene;
import se.llbit.json.*;
import se.llbit.log.Log;
import se.llbit.math.ColorUtil;
import se.llbit.math.Vector3;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

public class SceneUpgrader {
  /**
   * Upgrades the {@code scene} to the latest {@link Scene#SDF_VERSION}.
   * @param scene The scene to be upgraded inplace
   */
  public static void upgradeSceneJson(JsonObject scene) {
    // Dear future scene upgrader:
    //
    // Scene loading (Scene#importFromJson) should only ever see the current scene json format. This method should take
    //   any scene and upgrade it to the current latest SDF_VERSION.
    // Every change to the scene format should mean a bump in SDF_VERSION and an upgrade in this method. It should be
    //   possible from the __version number alone__ to know what upgrade is needed; no more scanning for which json
    //   field exists before upgrading (see upgradeLegacySceneJson for the hell).
    // Each change uses string literals not enums and constants (not constant variables), this is to avoid a future
    //   change affecting legacy scene conversion. A future upgrader should handle only its expected upgrade, not a
    //   scene with a mix of old/new upgrades.

    int version = scene.get("sdfVersion").intValue(-1);
    if (version < 0) {
      Log.info("Scene format version is missing, assuming this is scene version " + Scene.SDF_VERSION);
      return;
    }

    if (version < 11) {
      upgradeLegacySceneJson(scene);
    }
    if (version < 12) {
      // TODO: in future upgrade to 12 (and remove this comment)
    }
  }

  /**
   * Upgrades scene JSON saved by older versions to {@link Scene#SDF_VERSION} 10, in place.
   *
   * <p>Handles {@link Scene#SDF_VERSION} {@code 2}->{@code 10}. Version {@code 1} was NBT and is not supported.</p>
   *
   * <p>Many of these changes were made without bumping the version, so each step looks for keys in the old format and
   * does nothing if it finds none.</p>
   *
   * <p>The output must stay in the SDF 10 format independent of what later versions change, so the steps write SDF 10
   * values as literals instead of using current enums, defaults or serializers.</p>
   */
  public static JsonObject upgradeLegacySceneJson(JsonObject scene) {
    // Oldest change first.
    upgradeInfDof(scene);
    renameSkymapFileName(scene);
    addSkymapMode(scene);
    movePlayersToActors(scene);
    upgradeSunDrawTexture(scene);
    upgradeWaterHeight(scene);
    upgradeSunEnabled(scene);
    renameSkymapModes(scene);
    upgradeFog(scene);
    upgradeWaterShader(scene);
    replaceBlackSky(scene);
    upgradeGradientColors(scene);
    upgradeBeaconBeamColors(scene);
    upgradeDimensionId(scene);
    extractLecternBooks(scene);
    fixActorsInEntitiesArray(scene);
    return scene;
  }

  /** infDof was removed in SDF 2 (1e4002c86). */
  private static void upgradeInfDof(JsonObject scene) {
    withChildObject(scene, "camera", camera -> {
      JsonMember infDof = camera.remove("infDof");
      if (infDof != null && infDof.getValue().boolValue(false)) {
        camera.set("dof", new JsonString("Infinity"));
      }
    });
  }

  /** sky.skymapFileName was renamed to sky.skymap in SDF 2 (1a9e42722). */
  private static void renameSkymapFileName(JsonObject scene) {
    withChildObject(scene, "sky", sky ->
      moveField(sky, "skymapFileName", "skymap", UnaryOperator.identity()));
  }

  /**
   * sky.mode was added in SDF 3 (fe07dfa8a), before that the skymap was rendered when `skymap` was present.
   * <p>These skymap files are above-horizon only, with an option to mirror it below.</p>
   * TODO: Currently, we only support the mirrored kind. Unmirrored requires a ground color to fill below the horizon.
   */
  private static void addSkymapMode(JsonObject scene) {
    withChildObject(scene, "sky", sky -> {
      if (sky.get("mode").isUnknown() && !sky.get("skymap").stringValue("").isEmpty()) {
        sky.add("mode", "SKYMAP_PANORAMIC");
        if (!sky.get("skyMirrored").boolValue(true)) {
          Log.warn("Unmirrored skymaps from Chunky 1.2 and older are not supported.");
        }
      }
    });
  }

  /** Posable entities were moved to actors in SDF 6 (a6bce4f51). */
  private static void movePlayersToActors(JsonObject scene) {
    if (scene.get("actors").isUnknown() && scene.get("entities").isArray()) {
      JsonArray entities = new JsonArray();
      JsonArray actors = new JsonArray();

      for (JsonValue element : scene.get("entities").array()) {
        JsonObject entityObject = element.asObject();
        String kind = entityObject.get("kind").stringValue("");
        if (kind.equals("player")) {
          actors.add(element);
        } else {
          entities.add(element);
        }
      }
      scene.set("entities", entities);
      scene.set("actors", actors);
    }
  }

  /** sun.drawTexture was added in SDF 9 (780b40f4b). This upgrade sets it to always match sunEnabled (the behavior at the time). */
  private static void upgradeSunDrawTexture(JsonObject scene) {
    JsonValue sunEnabled = scene.get("sunEnabled");
    if (!sunEnabled.isUnknown()) {
      withChildObject(scene, "sun", sun -> {
        if (sun.get("drawTexture").isUnknown()) {
          sun.add("drawTexture", sunEnabled.boolValue(true));
        }
      });
    }
  }

  /** waterHeight > 0 represented enabled, replaced in SDF 9 (#863). */
  private static void upgradeWaterHeight(JsonObject scene) {
    if (!scene.get("waterHeight").isUnknown()) {
      double waterHeight = removeChild(scene, "waterHeight").doubleValue(0);

      scene.add("waterWorldEnabled", waterHeight > 0);
      scene.add("waterWorldHeight", waterHeight);
      scene.add("waterWorldHeightOffsetEnabled", true);
      scene.add("waterWorldClipEnabled", true);
    }
  }

  /** sunEnabled was replaced with sunSamplingStrategy in SDF 9 (#1215). */
  private static void upgradeSunEnabled(JsonObject scene) {
    if (scene.get("sunSamplingStrategy").isUnknown() && !scene.get("sunEnabled").isUnknown()) {
      boolean sunEnabled = removeChild(scene, "sunEnabled").boolValue(false);
      scene.add("sunSamplingStrategy", sunEnabled ? "FAST" : "NON_LUMINOUS");
    }
  }

  /** The SKYMAP_PANORAMIC and SKYMAP_SPHERICAL sky modes were renamed in SDF 9 (#1502). */
  private static void renameSkymapModes(JsonObject scene) {
    withChildObject(scene, "sky", sky -> {
      switch (sky.get("mode").stringValue("")) {
        case "SKYMAP_PANORAMIC" -> sky.set("mode", new JsonString("SKYMAP_EQUIRECTANGULAR"));
        case "SKYMAP_SPHERICAL" -> sky.set("mode", new JsonString("SKYMAP_ANGULAR"));
        default -> {
        }
      }
    });
  }

  /** Top-level fog fields were replaced with an object in SDF 9 (#1428). Fog was on when fogDensity > 0. */
  private static void upgradeFog(JsonObject scene) {
    if (scene.get("fog").isUnknown() && !scene.get("fogDensity").isUnknown() ) {
      double fogDensity = removeChild(scene, "fogDensity").doubleValue(0);

      JsonObject fogObj = new JsonObject();
      fogObj.add("mode", fogDensity > 0 ? "UNIFORM" : "NONE");
      fogObj.add("uniformDensity", fogDensity);
      fogObj.add("skyFogDensity", removeChild(scene, "skyFogDensity").doubleValue(1));
      fogObj.add("layers", new JsonArray(0));
      fogObj.add("fastFog", removeChild(scene, "fastFog").boolValue(true));
      if (!scene.get("fogColor").isUnknown()) {
        fogObj.add("color", removeChild(scene, "fogColor"));
      }

      scene.set("fog", fogObj);
    }
  }

  /**
   * stillWater and waterShader were replaced with waterShadingStrategy in SDF 9 (#1634).
   *
   * <p>waterShader was added in #1082. Before that the tiled normal map was the only water shader. Between the two,
   * both keys were saved and stillWater took priority.</p>
   */
  private static void upgradeWaterShader(JsonObject scene) {
    if (scene.get("waterShadingStrategy").isUnknown()
      && (!scene.get("stillWater").isUnknown() || !scene.get("waterShader").isUnknown())) {
      String waterShadingStrategy = "TILED_NORMALMAP";

      if (!scene.get("waterShader").isUnknown()) {
        String waterShader = removeChild(scene, "waterShader").stringValue("SIMPLEX");
        if (waterShader.equals("LEGACY"))
          waterShadingStrategy = "TILED_NORMALMAP";
        else if (waterShader.equals("SIMPLEX"))
          waterShadingStrategy = "SIMPLEX";
        else {
          Log.infof("Unknown water shader %s, using SIMPLEX", waterShader);
          waterShadingStrategy = "SIMPLEX";
        }
      }

      if (!scene.get("stillWater").isUnknown()) {
        if (removeChild(scene, "stillWater").boolValue(false)) {
          waterShadingStrategy = "STILL";
        }
      }

      scene.add("waterShadingStrategy", waterShadingStrategy);
    }
  }

  /** The BLACK sky mode was replaced with a black SOLID_COLOR sky in SDF 10 (#1784). */
  private static void replaceBlackSky(JsonObject scene) {
    withChildObject(scene, "sky", sky -> {
      if (sky.get("mode").stringValue("").equals("BLACK")) {
        sky.set("mode", new JsonString("SOLID_COLOR"));
        sky.set("color", rgbToJson(new Vector3(0, 0, 0)));
      }
    });
  }

  /** Sky gradient stops saved their colour as an rgb hex string until SDF 10 (#1784). */
  private static void upgradeGradientColors(JsonObject scene) {
    withChildObject(scene, "sky", sky ->
      withChildArray(sky, "gradient", gradient ->
        moveField(gradient, "rgb", "color", rgb -> {
          Vector3 color = new Vector3();
          try {
            ColorUtil.fromString(rgb.stringValue(""), 16, color);
          } catch (NumberFormatException e) {
            // Keep the malformed value: the sky fails to parse it and skips this stop, as it did before.
            return rgb;
          }
          return rgbToJson(color);
        })));
  }

  /** Beacon beam colours were saved as a packed int until SDF 10 (#1784). */
  private static void upgradeBeaconBeamColors(JsonObject scene) {
    withChildArray(scene, "actors", entityObject -> {
      String kind = entityObject.get("kind").stringValue("");
      if (kind.equals("beaconBeam")) {
        withChildObject(entityObject, "beamMaterials", beamMaterials -> {
          for (JsonMember member : beamMaterials.members) {
            JsonObject material = member.value.asObject();
            JsonValue color = material.get("color");
            if (color instanceof JsonNumber) {
              Vector3 newColor = new Vector3();
              ColorUtil.getRGBComponents(color.asInt(0), newColor);
              material.set("color", rgbToJson(newColor));
            }
          }
        });
      }
    });
  }

  /** world.dimension was saved as a numeric id until #1870, without a version bump (SDF 10). */
  private static void upgradeDimensionId(JsonObject scene) {
    withChildObject(scene, "world", world -> {
      JsonValue dimension = world.get("dimension");
      if (dimension instanceof JsonNumber) {
        String namespacedName = switch (dimension.intValue(0)) {
          case -1 -> "minecraft:the_nether";
          case 1 -> "minecraft:the_end";
          default -> "minecraft:overworld";
        };
        world.set("dimension", new JsonString(namespacedName));
      }
    });
  }

  /**
   * Books were separated from their lecterns in SDF 10 (#1376), without a version bump.
   *
   * <p>Lecterns with a book were poseable, so were saved in actors. Lecterns are no longer poseable, so they move to
   * entities before their books are extracted.</p>
   */
  private static void extractLecternBooks(JsonObject scene) {
    List<JsonValue> lecterns = removeEntities(scene, "actors", Set.of("lectern"));
    appendToChildArray(scene, "entities", lecterns);

    List<JsonValue> books = new ArrayList<>();
    withChildArray(scene, "entities", entityObject -> {
      String kind = entityObject.get("kind").stringValue("");
      if (kind.equals("lectern")) {
        if (entityObject.get("book").isObject()) {
          books.add(removeChild(entityObject, "book"));
        }
      }
    });
    appendToChildArray(scene, "actors", books);
  }

  /**
   * Players were incorrectly left in entities in #1376, this separates them.
   * <p>
   * This upgrade step also forcefully moves all poseable entities into the actors list, fixing old scene actors not
   * being present.
   */
  private static void fixActorsInEntitiesArray(JsonObject scene) {
    Set<String> actorKinds = Set.of("armor_stand", "beaconBeam", "book", "chicken", "cow", "mooshroom", "pig", "player",
      "sheep", "squid");

    List<JsonValue> actors = removeEntities(scene, "entities", actorKinds);
    appendToChildArray(scene, "actors", actors);
  }

  /** A color in the SDF 10 object format  */
  private static JsonObject rgbToJson(Vector3 color) {
    JsonObject json = new JsonObject();
    json.add("red", color.x);
    json.add("green", color.y);
    json.add("blue", color.z);
    return json;
  }

  /**
   * {@link JsonObject#remove(String)} returns null for missing keys, which differs from {@link JsonObject#get(String)}
   */
  private static JsonValue removeChild(JsonObject obj, String childName) {
    JsonMember child = obj.remove(childName);
    if (child != null) {
      return child.value;
    }
    return Json.UNKNOWN;
  }

  private static void withChildObject(JsonObject obj, String childName, Consumer<JsonObject> childConsumer) {
    JsonValue child = obj.get(childName);
    if (child.isObject()) {
      childConsumer.accept(child.asObject());
    }
  }

  /** Calls {@code elementConsumer} with each element of the {@code childName} array, if it exists. */
  private static void withChildArray(JsonObject obj, String childName, Consumer<JsonObject> elementConsumer) {
    JsonValue child = obj.get(childName);
    if (child.isArray()) {
      for (JsonValue element : child.asArray()) {
        elementConsumer.accept(element.asObject());
      }
    }
  }

  /**
   * Remove all {@code kinds} entities from the {@code childName} array. The removed entities are returned.
   * An empty list is returned if the array is not present.
   */
  private static List<JsonValue> removeEntities(JsonObject obj, String childName, Set<String> kinds) {
    List<JsonValue> removed = new ArrayList<>();
    JsonValue child = obj.get(childName);
    if (!child.isArray()) {
      return removed;
    }
    Iterator<JsonValue> iterator = child.asArray().iterator();
    while (iterator.hasNext()) {
      JsonValue element = iterator.next();
      if (kinds.contains(element.asObject().get("kind").stringValue(""))) {
        removed.add(element);
        iterator.remove();
      }
    }
    return removed;
  }

  /**
   * Appends {@code values} to the {@code childName} array.
   * Does nothing if {@code values} is empty.
   */
  private static void appendToChildArray(JsonObject obj, String childName, List<JsonValue> values) {
    if (values.isEmpty()) {
      return;
    }
    JsonValue child = obj.get(childName);
    if (!child.isArray()) {
      child = new JsonArray();
      obj.set(childName, child);
    }
    values.forEach(child.array()::add);
  }

  /**
   * Removes {@code oldName} applies {@code mapping} and stores the result as {@code newName} replacing existing values.
   *
   * <p>Does nothing if {@code oldName} is missing.</p>
   */
  private static void moveField(JsonObject object, String oldName, String newName, UnaryOperator<JsonValue> mapping) {
    JsonMember removed = object.remove(oldName);
    if (removed != null) {
      object.set(newName, mapping.apply(removed.getValue()));
    }
  }
}
