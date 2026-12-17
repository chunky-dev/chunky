/* Copyright (c) 2012-2022 Jesper Öqvist <jesper@llbit.se>
 * Copyright (c) 2012-2022 Chunky contributors
 *
 * This file is part of Chunky.
 *
 * Chunky is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Chunky is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * You should have received a copy of the GNU General Public License
 * along with Chunky.  If not, see <http://www.gnu.org/licenses/>.
 */
package se.llbit.chunky.renderer.scene;

import it.unimi.dsi.fastutil.io.FastBufferedInputStream;
import it.unimi.dsi.fastutil.io.FastBufferedOutputStream;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import org.apache.commons.math3.util.FastMath;
import it.unimi.dsi.fastutil.objects.ObjectObjectImmutablePair;
import se.llbit.chunky.PersistentSettings;
import se.llbit.chunky.block.BlockSpec;
import se.llbit.chunky.block.Void;
import se.llbit.chunky.block.minecraft.Air;
import se.llbit.chunky.block.Block;
import se.llbit.chunky.block.minecraft.Lava;
import se.llbit.chunky.block.minecraft.Water;
import se.llbit.chunky.block.legacy.LegacyBlocksFinalizer;
import se.llbit.chunky.chunk.BlockPalette;
import se.llbit.chunky.chunk.ChunkData;
import se.llbit.chunky.chunk.EmptyChunkData;
import se.llbit.chunky.chunk.biome.BiomeData;
import se.llbit.chunky.entity.*;
import se.llbit.chunky.main.Chunky;
import se.llbit.chunky.model.minecraft.WaterModel;
import se.llbit.chunky.plugin.PluginApi;
import se.llbit.chunky.renderer.*;
import se.llbit.chunky.renderer.export.PictureExportFormat;
import se.llbit.chunky.renderer.export.PictureExportFormats;
import se.llbit.chunky.renderer.postprocessing.PostProcessingFilter;
import se.llbit.chunky.renderer.postprocessing.PostProcessingFilters;
import se.llbit.chunky.renderer.postprocessing.PreviewFilter;
import se.llbit.chunky.renderer.projection.ParallelProjector;
import se.llbit.chunky.renderer.projection.ProjectionMode;
import se.llbit.chunky.renderer.renderdump.RenderDump;
import se.llbit.chunky.renderer.scene.biome.BiomeBlendingUtility;
import se.llbit.chunky.renderer.scene.biome.BiomeStructure;
import se.llbit.chunky.renderer.scene.fog.Fog;
import se.llbit.chunky.renderer.scene.fog.FogMode;
import se.llbit.chunky.renderer.scene.volumetricfog.FogVolume;
import se.llbit.chunky.renderer.scene.volumetricfog.FogVolumeShape;
import se.llbit.chunky.renderer.scene.volumetricfog.FogVolumeStore;
import se.llbit.chunky.renderer.scene.watershading.LegacyWaterShader;
import se.llbit.chunky.renderer.scene.watershading.SimplexWaterShader;
import se.llbit.chunky.renderer.scene.watershading.StillWaterShader;
import se.llbit.chunky.renderer.scene.watershading.WaterShader;
import se.llbit.chunky.renderer.scene.watershading.WaterShadingStrategy;
import se.llbit.chunky.renderer.scene.biome.ChunkBiomeBlendingHelper;
import se.llbit.chunky.renderer.scene.sky.Sky;
import se.llbit.chunky.renderer.scene.sky.Sun;
import se.llbit.chunky.resources.BitmapImage;
import se.llbit.chunky.resources.OctreeFileFormat;
import se.llbit.chunky.world.*;
import se.llbit.chunky.world.biome.ArrayBiomePalette;
import se.llbit.chunky.world.biome.Biome;
import se.llbit.chunky.world.biome.BiomePalette;
import se.llbit.chunky.world.biome.Biomes;
import se.llbit.chunky.world.material.WaterPlaneMaterial;
import se.llbit.chunky.world.region.MCRegion;
import se.llbit.json.*;
import se.llbit.log.Log;
import se.llbit.math.*;
import se.llbit.math.structures.Position2IntStructure;
import se.llbit.nbt.*;
import se.llbit.util.*;
import se.llbit.util.annotation.NotNull;
import se.llbit.util.concurrent.ChunkyThread;
import se.llbit.util.io.PositionalInputStream;
import se.llbit.util.io.ZipExport;
import se.llbit.util.mojangapi.MinecraftProfile;

import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static se.llbit.math.QuickMath.prevMul16;

/**
 * Encapsulates scene and render state.
 *
 * <p>Render state is stored in a sample buffer. Two frame buffers
 * are also kept for when a snapshot should be rendered.
 */
public class Scene implements Configurable {
  public static final int DEFAULT_DUMP_FREQUENCY = 500;
  public static final String EXTENSION = ".json";

  /** The current Scene Description Format (SDF) version. */
  public static final int SDF_VERSION = 11;

  /**
   * Minimum exposure.
   */
  public static final double MIN_EXPOSURE = -10;

  /**
   * Maximum exposure.
   */
  public static final double MAX_EXPOSURE = 10;

  /**
   * Default gamma for the gamma correction post process.
   */
  public static final float DEFAULT_GAMMA = 2.2f;

  /**
   * Default emitter intensity.
   */
  public static final double DEFAULT_EMITTER_INTENSITY = 13;

  /**
   * Minimum emitter intensity.
   */
  public static final double MIN_EMITTER_INTENSITY = 0;

  /**
   * Maximum emitter intensity.
   */
  public static final double MAX_EMITTER_INTENSITY = 1000;

  /**
   * Default method for emitter mapping.
   */
  public static final EmitterMappingType DEFAULT_EMITTER_MAPPING_TYPE =
      EmitterMappingType.BRIGHTEST_CHANNEL;

  /**
   * Default exponent for emitter mapping.
   */
  public static final double DEFAULT_EMITTER_MAPPING_EXPONENT = 1.5;

  /**
   * Minimum emitter mapping exponent.
   */
  public static final double MIN_EMITTER_MAPPING_EXPONENT = 0;

  /**
   * Maximum emitter mapping exponent.
   */
  public static final double MAX_EMITTER_MAPPING_EXPONENT = 5;

  /**
   * Default exposure.
   */
  public static final double DEFAULT_EXPOSURE = 0.0;

  /**
   * Default fog density.
   */
  public static final double DEFAULT_FOG_DENSITY = 0.0;

  /**
   * Default post processing filter.
   */
  public static final String DEFAULT_POSTPROCESSING_FILTER_ID = "GAMMA";

  private static boolean invalidWarn = false;

  protected final Sky sky = new Sky(this);
  protected final Camera camera = new Camera(this);
  protected final Sun sun = new Sun(this);
  public int sdfVersion = -1;
  public String name = "default_" + new SimpleDateFormat("yyyy-MM-dd_HH-mm-ss").format(new Date());

  public CanvasConfig canvasConfig = new CanvasConfig();

  public ArrayList<PostProcessingFilter> postprocessingFilters = new ArrayList<>();
  private PictureExportFormat pictureExportFormat = PictureExportFormats.PNG;
  /**
   * Total render time in milliseconds
   */
  public long renderTime;
  /**
   * Last render pass time in nanoseconds
   */
  public long lastPassTime;
  /**
   * Current SPP for the scene.
   */
  public int spp = 0;
  protected double exposure = DEFAULT_EXPOSURE;
  /**
   * Target SPP for the scene.
   */
  protected int sppTarget = PersistentSettings.getSppTargetDefault();
  /**
   * Branch count for the scene.
   */
  // TODO: Make branched path tracing work on the new path tracer.
  // protected int branchCount = PersistentSettings.getBranchCountDefault();
  protected int branchCount = 1;
  /**
   * Recursive ray depth limit (not including Russian Roulette).
   */
  protected int rayDepth = PersistentSettings.getRayDepthDefault();
  protected String worldPath = "";
  protected Dimension.Identifier worldDimension = Dimension.Identifier.OVERWORLD;
  protected RenderMode mode = RenderMode.PREVIEW;
  protected int dumpFrequency = DEFAULT_DUMP_FREQUENCY;
  protected boolean saveSnapshots = false;
  protected double emitterIntensity = DEFAULT_EMITTER_INTENSITY;
  protected double emitterMappingExponent = DEFAULT_EMITTER_MAPPING_EXPONENT;
  protected EmitterMappingType emitterMappingType = DEFAULT_EMITTER_MAPPING_TYPE;
  protected EmitterSamplingStrategy emitterSamplingStrategy = EmitterSamplingStrategy.NONE;

  protected SunSamplingStrategy sunSamplingStrategy = SunSamplingStrategy.SAMPLE_THROUGH_OPACITY;

  protected WaterShadingStrategy waterShadingStrategy = WaterShadingStrategy.valueOf(PersistentSettings.getWaterShadingStrategy());
  private final StillWaterShader stillWaterShader = new StillWaterShader();
  private final LegacyWaterShader legacyWaterShader = new LegacyWaterShader();
  private final SimplexWaterShader simplexWaterShader = new SimplexWaterShader();

  private WaterShader currentWaterShader = getWaterShader(waterShadingStrategy);

  protected boolean waterPlaneEnabled = false;
  protected double waterPlaneHeight = World.SEA_LEVEL;
  protected boolean waterPlaneOffsetEnabled = true;
  protected boolean waterPlaneChunkClip = true;

  public final Fog fog = new Fog(this);

  protected boolean biomeColors = true;
  protected int biomeBlendingRadius = 2;
  protected boolean transparentSky = false;
  protected Collection<ChunkPosition> chunks = new ArrayList<>();
  protected JsonObject cameraPresets = new JsonObject();
  /**
   * Indicates if the render should be forced to reset.
   */
  protected ResetReason resetReason = ResetReason.NONE;

  /**
   * World reference.
   */
  @NotNull private World loadedWorld = EmptyWorld.INSTANCE;

  /**
   * Octree origin.
   */
  protected Vector3i origin = new Vector3i();

  /**
   * Actual upper y bound (might be lower than yClipMax).
   */
  protected int yMax = 256;
  /**
   * Actual lower y bound (might be higher than yClipMin).
   */
  protected int yMin = 0;

  private BlockPalette palette;
  private Octree worldOctree;

  private final SceneEntities entities = new SceneEntities();
  private final FogVolumeStore fogVolumeStore = new FogVolumeStore();
  private final ArrayList<CloudLayer> cloudLayers = new ArrayList<>(0);

  /** Material properties for this scene. */
  public Map<String, JsonValue> materials = new HashMap<>();
  public Map<BlockSpec, JsonValue> paletteMaterials = new HashMap<>();
  private Map<Integer, JsonValue> tempMaterialMap = new HashMap<>();

  /** Lower Y clip plane. */
  public int yClipMin = 0;

  /** Upper Y clip plane. */
  public int yClipMax = 256;

  /**
   * Current time in seconds. Adjusts animated blocks like fire.
   */
  private double animationTime = 0;

  private BiomeStructure grassTexture;
  private BiomeStructure foliageTexture;
  private BiomeStructure dryFoliageTexture;
  private BiomeStructure waterTexture;

  /** This is the 8-bit channel frame buffer. */
  protected BitmapImage frontBuffer;

  private BitmapImage backBuffer;

  /**
   * HDR sample buffer for the render output.
   *
   * <p>Note: the sample buffer is initially null, it is only
   * initialized if the scene will be used for rendering.
   * This avoids allocating new sample buffers each time
   * we want to copy the scene state to a temporary scene.
   *
   * <p>TODO: render buffers (sample buffer, alpha channel, etc.)
   * should really be moved somewhere else and not be so tightly
   * coupled to the scene settings.
   */
  protected double[] samples;

  private AlphaBuffer alphaBuffer = new AlphaBuffer();

  private boolean finalized = false;

  private boolean finalizeBuffer = false;

  private boolean forceReset = false;

  private Grid emitterGrid;

  private int gridSize = PersistentSettings.getGridSizeDefault();

  private boolean preventNormalEmitterWithSampling = PersistentSettings.getPreventNormalEmitterWithSampling();

  /**
   * Hide unknown blocks. This is done at intersection time, the unknown blocks are still in the octree.
   */
  private boolean hideUnknownBlocks = false;

  /**
   * The octree implementation to use
   */
  private String octreeImplementation = PersistentSettings.getOctreeImplementation();

  /**
   * The BiomeStructure implementation to use
   */
  private String biomeStructureImplementation = PersistentSettings.getBiomeStructureImplementation();

  /**
   * Additional data that is associated with a scene, this can be used by plugins
   */
  private JsonObject additionalData = new JsonObject();

  private String renderer = DefaultRenderManager.ChunkyPathTracerID;
  private String previewRenderer = DefaultRenderManager.ChunkyPreviewID;

  protected volatile boolean isLoading = false;

  /**
   * Creates a scene with all default settings.
   *
   * <p>Note: this does not initialize the render buffers for the scene!
   * Render buffers are initialized either by using loadDescription(),
   * fromJson(), or fromJson(), or by calling initBuffers().
   */
  public Scene() {
    sppTarget = PersistentSettings.getSppTargetDefault();
    branchCount = PersistentSettings.getBranchCountDefault();

    palette = new BlockPalette();
    worldOctree = new Octree(octreeImplementation, 1);
    emitterGrid = null;
    try {
      postprocessingFilters.add(PostProcessingFilters.getPostProcessingFilterFromId(DEFAULT_POSTPROCESSING_FILTER_ID).get()
          .newInstance());
    } catch (InstantiationException | IllegalAccessException ex) {
      throw new RuntimeException(ex);
    }

  }

  /**
   * Delete all scene files from the scene directory, leaving only
   * snapshots untouched.
   */
  public static void delete(String name, File sceneDir) {
    String[] extensions = {
        ".json", ".dump", ".octree2", ".emittergrid", ".foliage", ".grass", ".json.backup", ".dump.backup",
    };
    for (String extension : extensions) {
      File file = new File(sceneDir, name + extension);
      if (file.isFile()) {
        //noinspection ResultOfMethodCallIgnored
        file.delete();
      }
    }
  }

  /**
   * Export the scene to a zip file.
   */
  public static void exportToZip(File sceneDirectory, String name, File targetFile) {
    String[] extensions = { ".json", ".dump", ".octree2", ".foliage", ".grass", ".emittergrid", };
    ZipExport.zip(targetFile, sceneDirectory, name, extensions);
  }

  /**
   * This initializes the render buffers when initializing the
   * scene and after scene canvas size changes.
   */
  public synchronized void initBuffers() {
    frontBuffer = new BitmapImage(canvasConfig.getWidth(), canvasConfig.getHeight());
    backBuffer = new BitmapImage(canvasConfig.getWidth(), canvasConfig.getHeight());
    alphaBuffer.reset();
    samples = new double[canvasConfig.getPixelCount() * 3];
  }

  /**
   * Creates a copy of another scene.
   */
  public Scene(Scene other) {
    copyState(other);
    copyTransients(other);
  }

  /**
   * Import scene state from another scene.
   */
  public synchronized void copyState(Scene other, boolean copyChunks) {
    if (copyChunks) {
      loadedWorld = other.loadedWorld;
      worldPath = other.worldPath;
      worldDimension = other.worldDimension;

      // The octree reference is overwritten to save time.
      // When the other scene is changed it must create a new octree.
      palette = other.palette;
      worldOctree = other.worldOctree;

      entities.copyState(other.entities);

      grassTexture = other.grassTexture;
      foliageTexture = other.foliageTexture;
      dryFoliageTexture = other.dryFoliageTexture;
      waterTexture = other.waterTexture;
      origin.set(other.origin);
      yMin = other.yMin;
      yMax = other.yMax;

      chunks = other.chunks;

      emitterGrid = other.emitterGrid;
    }

    // Copy material properties.
    materials = other.materials;
    paletteMaterials = other.paletteMaterials;
    tempMaterialMap = other.tempMaterialMap;

    exposure = other.exposure;

    waterShadingStrategy = other.waterShadingStrategy;
    setCurrentWaterShader(waterShadingStrategy);
    currentWaterShader.set(other.currentWaterShader);
    fog.set(other.fog);
    fogVolumeStore.copyState(other.fogVolumeStore);
    cloudLayers.clear();
    cloudLayers.addAll(other.cloudLayers);
    biomeColors = other.biomeColors;
    biomeBlendingRadius = other.biomeBlendingRadius;
    sunSamplingStrategy = other.sunSamplingStrategy;
    emitterIntensity = other.emitterIntensity;
    emitterMappingExponent = other.emitterMappingExponent;
    emitterMappingType = other.emitterMappingType;
    emitterSamplingStrategy = other.emitterSamplingStrategy;
    preventNormalEmitterWithSampling = other.preventNormalEmitterWithSampling;
    transparentSky = other.transparentSky;
    yClipMin = other.yClipMin;
    yClipMax = other.yClipMax;

    camera.set(other.camera);
    sun.set(other.sun);
    sky.set(other.sky);

    waterPlaneEnabled = other.waterPlaneEnabled;
    waterPlaneHeight = other.waterPlaneHeight;
    waterPlaneOffsetEnabled = other.waterPlaneOffsetEnabled;
    waterPlaneChunkClip = other.waterPlaneChunkClip;

    hideUnknownBlocks = other.hideUnknownBlocks;

    spp = other.spp;
    renderTime = other.renderTime;
    lastPassTime = other.lastPassTime;

    resetReason = other.resetReason;

    finalized = false;

    canvasConfig.copyState(other.canvasConfig);
    if (samples != other.samples) {
      backBuffer = other.backBuffer;
      frontBuffer = other.frontBuffer;
      samples = other.samples;
    }
    // TODO: could we copy it without resetting if the export format and camera perspective didn't change?
    alphaBuffer.reset();

    octreeImplementation = other.octreeImplementation;

    animationTime = other.animationTime;

    renderer = other.renderer;
    previewRenderer = other.previewRenderer;

    additionalData = other.additionalData;
  }

  /**
   * Import scene state from another scene.
   */
  public synchronized void copyState(Scene other) {
    copyState(other, true);
  }

  /**
   * Save the scene description, render dump, and foliage
   * and grass textures.
   *
   * @throws IOException
   * @throws InterruptedException
   */
  public synchronized void saveScene(SceneIOProvider ioContext, TaskTracker taskTracker)
      throws IOException {
    try (TaskTracker.Task task = taskTracker.task("Saving scene", 2)) {
      task.update(1);

      try (BufferedOutputStream out = new BufferedOutputStream(ioContext.getSceneDescriptionOutputStream(name))) {
        saveDescription(out);
      }

      saveOctree(ioContext, taskTracker);
      saveDump(ioContext, taskTracker);
      saveEmitterGrid(ioContext, taskTracker);
    }
  }

  /**
   * Load a stored scene by file name.
   *
   * @param sceneName file name of the scene to load
   */
  public synchronized void loadScene(RenderContext context, String sceneName, TaskTracker taskTracker)
      throws IOException {
    isLoading = true;
    try {
      try {
        loadDescription(context.getSceneDescriptionInputStream(sceneName));
      } catch (FileNotFoundException e) {
        // scene.json not found, try loading the backup file
        Log.info("Scene description file not found, trying to load the backup file instead", e);
        loadDescription(context.getSceneFileInputStream(sceneName + Scene.EXTENSION + ".backup"));
      }

      if (sdfVersion < SDF_VERSION) {
        Log.warn("Old scene version detected! The scene may not have been loaded correctly.");
      } else if (sdfVersion > SDF_VERSION) {
        Log.warn("This scene was created with a newer version of Chunky! The scene may not have been loaded correctly.");
      }

      // Load the configured skymap file.
      sky.reloadSkymap(context);

      loadedWorld = EmptyWorld.INSTANCE;
      if (!worldPath.isEmpty()) {
        File worldDirectory = new File(worldPath);
        if (World.isWorldDir(worldDirectory)) {
          loadedWorld = World.loadWorld(worldDirectory, worldDimension, World.LoggedWarnings.NORMAL);
        } else {
          Log.info("Could not load world: " + worldPath);
        }
      }

      loadDump(context, taskTracker);

      if (spp == 0) {
        mode = RenderMode.PREVIEW;
      } else if (mode == RenderMode.RENDERING) {
        mode = RenderMode.PAUSED;
      }

      boolean emitterGridNeedChunkReload = false;
      Map<RegionPosition, List<ChunkPosition>> chunksToLoadByRegion = ChunkSelectionTracker.selectionByRegion(chunks);
      boolean octreeLoaded = loadOctree(context, taskTracker, chunksToLoadByRegion);
      palette.blockSpecs().forEach(blockSpec -> {
        int id = palette.indexOf(blockSpec);
        JsonValue properties = tempMaterialMap.get(id);
        if (properties != null) {
          paletteMaterials.put(blockSpec, tempMaterialMap.get(id).copy());
        }
      });
      tempMaterialMap.clear();
      importPaletteMaterials();
      if (emitterSamplingStrategy != EmitterSamplingStrategy.NONE) {
        emitterGridNeedChunkReload = !loadEmitterGrid(context, taskTracker);
      }
      if (emitterGridNeedChunkReload || !octreeLoaded) {
        // Could not load stored octree or emitter grid.
        // Load the chunks from the world.
        if (loadedWorld == EmptyWorld.INSTANCE) {
          Log.warn("Could not load chunks (no world found for scene)");
        } else {
          loadChunks(taskTracker, loadedWorld, chunksToLoadByRegion);
        }
      }

      notifyAll();
    } finally {
      isLoading = false;
    }
  }

  /**
   * Set the exposure value
   */
  public synchronized void setExposure(double value) {
    exposure = value;
    if (mode == RenderMode.PREVIEW) {
      // don't interrupt the render if we are currently rendering
      refresh();
    }
  }

  /**
   * @return Current exposure value
   */
  public double getExposure() {
    return exposure;
  }

  /**
   * Set sun sampling strategy.
   */
  public synchronized void setSunSamplingStrategy(SunSamplingStrategy strategy) {
    if (strategy != this.sunSamplingStrategy) {
      this.sunSamplingStrategy = strategy;
      refresh();
    }
  }

  /**
   * Get sun sampling strategy.
   */
  public SunSamplingStrategy getSunSamplingStrategy() {
    return this.sunSamplingStrategy;
  }

  /**
   * @return <code>true</code> if emitters are enabled
   */
  public boolean getEmittersEnabled() {
    return emitterIntensity > Constants.EPSILON;
  }

  /**
   * @return The <code>BlockPalette</code> for the scene
   */
  public BlockPalette getPalette() { return palette; }

  /**
   * Trace a ray in this scene. This offsets the ray origin to
   * move it into the scene coordinate space.
   */
  public void rayTrace(RayTracer rayTracer, WorkerState state) {
    state.ray.o.x -= origin.x;
    state.ray.o.y -= origin.y;
    state.ray.o.z -= origin.z;

    if(camera.getProjectionMode() == ProjectionMode.PARALLEL) {
      ParallelProjector.fixRay(state.ray, this);
    }

    rayTracer.trace(this, state);
  }

  /**
   * Find closest intersection between ray and scene.
   * This advances the ray by updating the ray origin if an intersection is found.
   *
   * @param ray ray to test against scene
   * @return <code>true</code> if an intersection was found
   */
  public boolean intersect(Ray ray, IntersectionRecord intersectionRecord, Random random) {
    boolean hit = false;

    if (Double.isNaN(ray.d.x) || Double.isNaN(ray.d.y) || Double.isNaN(ray.d.z) ||
        (ray.d.x == 0 && ray.d.y == 0 && ray.d.z == 0)) {
      if (!invalidWarn) {
        Log.warnf("Invalid ray with direction (%f, %f, %f).\n" +
            "This is a bug! Please report it at:\n" +
            "    https://github.com/chunky-dev/chunky/issues/",
            ray.d.x, ray.d.y, ray.d.z);
        invalidWarn = true;
      }
      ray.d.set(0, 1, 0);
    }

    if (worldOctree.closestIntersection(ray, intersectionRecord, this)) {
      Material prevMat = ray.getCurrentMedium();
      if (intersectionRecord.distance <= Constants.EPSILON && prevMat != Void.INSTANCE
          && prevMat != Air.INSTANCE && prevMat != WaterPlaneMaterial.INSTANCE) {
        intersectionRecord.reset();
      } else {
        hit = true;
      }
    }

    IntersectionRecord intersectionTest = new IntersectionRecord();
    if (entities.closestIntersection(ray, intersectionTest, this)
        && intersectionTest.distance < intersectionRecord.distance - Constants.EPSILON) {
      hit = true;
      if (intersectionTest.material == Air.INSTANCE) {
        // Exiting sphere; need to get material at exit point.
        Ray testRay = new Ray(ray);
        testRay.o.scaleAdd(intersectionTest.distance, testRay.d);
        testRay.o.scaleAdd(-Constants.OFFSET, intersectionTest.n);
        intersectionTest.material = getWorldMaterial(testRay);
      }
      intersectionRecord.distance = intersectionTest.distance;
      intersectionRecord.setNormal(intersectionTest);
      intersectionRecord.color.set(intersectionTest.color);
      intersectionRecord.material = intersectionTest.material;
      intersectionRecord.flags = intersectionTest.flags;
    }

    intersectionTest.reset();
    if (waterPlaneEnabled && waterPlaneIntersection(ray, intersectionTest)
        && intersectionTest.distance < intersectionRecord.distance - Constants.EPSILON) {
      hit = true;
      intersectionRecord.distance = intersectionTest.distance;
      intersectionRecord.setNormal(intersectionTest);
      intersectionRecord.color.set(intersectionTest.color);
      intersectionRecord.material = intersectionTest.material;
      intersectionRecord.flags = intersectionTest.flags;
    }

    if (random != null) {
      intersectionTest.reset();
      if (ray.getCurrentMedium().volumeIntersect(intersectionTest, random)
          && intersectionTest.distance < intersectionRecord.distance - Constants.EPSILON) {
        hit = true;
        intersectionRecord.distance = intersectionTest.distance;
        intersectionRecord.setNormal(intersectionTest);
        intersectionRecord.color.set(intersectionTest.color);
        intersectionRecord.material = intersectionTest.material;
        intersectionRecord.flags = intersectionTest.flags;
      }

      intersectionTest.reset();
      if (fogVolumeStore.closestIntersection(ray, intersectionTest, this, random)
          && intersectionTest.distance < intersectionRecord.distance) {
        hit = true;
        intersectionRecord.distance = intersectionTest.distance;
        intersectionRecord.setNormal(intersectionTest);
        intersectionRecord.color.set(intersectionTest.color);
        intersectionRecord.material = intersectionTest.material;
        intersectionRecord.flags = intersectionTest.flags;
      }

      for (CloudLayer cloudLayer : cloudLayers) {
        intersectionTest.reset();
        if (cloudLayer.closestIntersection(ray, intersectionTest, this, random)
            && intersectionTest.distance < intersectionRecord.distance) {
          hit = true;
          if (intersectionTest.material == Air.INSTANCE) {
            // Exiting cloud; need to get material at exit point.
            Ray ray2 = new Ray(ray);
            ray2.o.scaleAdd(intersectionTest.distance, ray2.d);
            ray2.o.scaleAdd(-Constants.OFFSET, intersectionTest.n);
            intersectionTest.material = getWorldMaterial(ray2);
          }
          intersectionRecord.distance = intersectionTest.distance;
          intersectionRecord.setNormal(intersectionTest);
          intersectionRecord.color.set(intersectionTest.color);
          intersectionRecord.material = intersectionTest.material;
          intersectionRecord.flags = intersectionTest.flags;
        }
      }
    }

    if (hit && intersectionRecord.material == Air.INSTANCE
        && isUnderWaterPlane(ray.o.rScaleAdd(intersectionRecord.distance
        + Constants.OFFSET, ray.d))) {
      intersectionRecord.material = WaterPlaneMaterial.INSTANCE;
    }

    return hit;
  }

  private boolean waterPlaneIntersection(Ray ray, IntersectionRecord intersectionRecord) {
    double t = (getEffectiveWaterPlaneHeight() - ray.o.y - origin.y) / ray.d.y;
    if (t < Constants.EPSILON) {
      return false;
    }
    double posX = ray.o.x + t * ray.d.x;
    double posY = ray.o.y + t * ray.d.y;
    double posZ = ray.o.z + t * ray.d.z;
    if (getWaterPlaneChunkClip()) {
      if (isChunkLoaded((int)Math.floor(posX), (int)Math.floor(posY), (int)Math.floor(posZ))) {
        return false;
      }
    }
    intersectionRecord.distance = t;
    Vector3 shadeNormal = currentWaterShader.doWaterShading(posX, posY, posZ, intersectionRecord, animationTime);
    intersectionRecord.shadeN.set(shadeNormal);
    if (ray.d.y < 0) {
      WaterPlaneMaterial.INSTANCE.getColor(intersectionRecord);
      intersectionRecord.n.set(0, 1, 0);
      intersectionRecord.material = WaterPlaneMaterial.INSTANCE;
    } else if (ray.d.y > 0) {
      Air.INSTANCE.getColor(intersectionRecord);
      intersectionRecord.n.set(0, -1, 0);
      intersectionRecord.shadeN.scale(-1);
      intersectionRecord.material = Air.INSTANCE;
    } else {
      return false;
    }
    return true;
  }

  public boolean isUnderWaterPlane(double x, double y, double z) {
    if (waterPlaneEnabled && y + origin.y < getEffectiveWaterPlaneHeight()) {
      if (waterPlaneChunkClip) {
        return !isChunkLoaded((int) QuickMath.floor(x), (int) QuickMath.floor(y),
            (int) QuickMath.floor(z));
      }
      return true;
    }
    return false;
  }

  public boolean isUnderWaterPlane(Vector3 pos) {
    return isUnderWaterPlane(pos.x, pos.y, pos.z);
  }

  public Block waterPlaneMaterial(Vector3 pos) {
    return isUnderWaterPlane(pos) ? WaterPlaneMaterial.INSTANCE : Air.INSTANCE;
  }

  /**
   * Calculate sky occlusion.
   * @return occlusion value (1 = occluded, 0 = transparent)
   */
  public double skyOcclusion(WorkerState state) {
    Ray ray = state.ray;
    IntersectionRecord intersectionRecord = state.intersectionRecord;
    double occlusion = 1.0;
    while (occlusion > Constants.EPSILON) {
      intersectionRecord.reset();
      if (!intersect(ray, intersectionRecord, state.random)) {
        break;
      } else {
        occlusion *= (1 - intersectionRecord.color.w * intersectionRecord.material.alpha);
        ray.o.scaleAdd((intersectionRecord.distance + Constants.OFFSET), ray.d);
        if (!intersectionRecord.isNoMediumChange()) {
          ray.setCurrentMedium(intersectionRecord.material);
        }
      }
    }
    return 1 - occlusion;
  }

  /**
   * Reload all loaded chunks.
   */
  public synchronized void reloadChunks(TaskTracker taskTracker) {
    if (loadedWorld == EmptyWorld.INSTANCE) {
      Log.warn("Can not reload chunks for scene - world directory not found!");
      return;
    }
    loadedWorld = World.loadWorld(loadedWorld.getWorldDirectory(), worldDimension, World.LoggedWarnings.NORMAL);
    loadChunks(taskTracker, loadedWorld, ChunkSelectionTracker.selectionByRegion(chunks));
    refresh();
  }

  @PluginApi
  public synchronized void loadChunks(TaskTracker taskTracker, World world, Collection<ChunkPosition> chunksToLoadByRegion) {
    loadChunks(taskTracker, world, ChunkSelectionTracker.selectionByRegion(chunksToLoadByRegion));
  }

  /**
   * Load chunks into the octree.
   *
   * <p>This is the main method loading all voxels into the octree.
   * The octree finalizer is then run to compute block properties like fence
   * connectedness.
   */
  public synchronized void loadChunks(TaskTracker taskTracker, World world, Map<RegionPosition, List<ChunkPosition>> chunksToLoadByRegion) {
    if (world == null)
      return;

    isLoading = true;

    yMin = yClipMin;
    yMax = yClipMax;

    int numChunks = 0;

    BiomeStructure.Factory biomeStructureFactory = BiomeStructure.get(this.biomeStructureImplementation);

    Dimension dimension = world.currentDimension();

    try (TaskTracker.Task task = taskTracker.task("(1/7) Loading regions")) {
      task.update(2, 1);

      loadedWorld = world;
      worldPath = loadedWorld.getWorldDirectory().getAbsolutePath();
      worldDimension = world.currentDimension().getDimensionId();

      if (chunksToLoadByRegion.isEmpty()) {
        return;
      }

      int requiredDepth = calculateOctreeOrigin(chunksToLoadByRegion, false);

      // Create new octree to fit all chunks.
      palette = new BlockPalette(paletteMaterials);
      worldOctree = new Octree(octreeImplementation, requiredDepth);

      grassTexture = biomeStructureFactory.create();
      foliageTexture = biomeStructureFactory.create();
      dryFoliageTexture = biomeStructureFactory.create();
      waterTexture = biomeStructureFactory.create();

      if (emitterSamplingStrategy != EmitterSamplingStrategy.NONE) {
        emitterGrid = new Grid(gridSize);
      }

      for (RegionPosition region : chunksToLoadByRegion.keySet()) {
        dimension.getRegion(region).parse(yMin, yMax);
      }
    }

    try (TaskTracker.Task task = taskTracker.task("(2/7) Loading entities")) {
      entities.loadPlayers(task, dimension);
    }

    BiomePalette biomePalette = new ArrayBiomePalette();

    Set<ChunkPosition> nonEmptyChunks = new HashSet<>();
    Set<ChunkPosition> legacyChunks = new HashSet<>();

    Position2IntStructure biomePaletteIdxStructure = biomeStructureFactory.createIndexStructure();
    boolean use3dBiomes = biomeStructureFactory.is3d();
    Map<ChunkPosition, ChunkBiomeBlendingHelper> biomeBlendingHelper = new HashMap<>();

    Set<RegionPosition> loadedRegions = new HashSet<>();
    Set<ChunkPosition> loadedChunks = new HashSet<>();

    try (TaskTracker.Task task = taskTracker.task("(3/7) Loading chunks")) {
      int done = 1;
      int target = 0;
      for (List<ChunkPosition> value : chunksToLoadByRegion.values()) {
        target += value.size();
      }

      RegionPosition[] regionPositions = chunksToLoadByRegion.keySet().toArray(new RegionPosition[0]);

      int[] cubeWorldBlocks = new int[16*16*16];

      ExecutorService executor = ChunkyThread.addExecutorService(Executors::newSingleThreadExecutor);

      ChunkData[] regionParsingDataArray = new ChunkData[MCRegion.CHUNKS_X * MCRegion.CHUNKS_Z];
      ChunkData[] chunkLoadingDataArray = new ChunkData[MCRegion.CHUNKS_X * MCRegion.CHUNKS_Z];

      BiFunction<RegionPosition, ChunkData[], Future<List<ObjectObjectImmutablePair<ChunkPosition, ChunkData>>>> createRegionDataFuture = (regionPosition, chunkDataArray) -> executor.submit(() -> {
        List<ChunkPosition> chunkPositionsToLoad = chunksToLoadByRegion.get(regionPosition);
        List<ObjectObjectImmutablePair<ChunkPosition, ChunkData>> chunkDataPairs = new ArrayList<>();

        for (int i = 0, chunkPositionsToLoadSize = chunkPositionsToLoad.size(); i < chunkPositionsToLoadSize; i++) {
          ChunkPosition chunkPosition = chunkPositionsToLoad.get(i);
          Mutable<ChunkData> chunkData = new Mutable<>(chunkDataArray[i]);
          dimension.getChunk(chunkPosition).getChunkData(chunkData, palette, biomePalette, yMin, yMax);
          chunkDataArray[i] = chunkData.get();
          chunkDataPairs.add(new ObjectObjectImmutablePair<>(chunkPosition, chunkData.get()));
        }
        return chunkDataPairs;
      });

      //Initialise first chunk data for the for loop
      Future<List<ObjectObjectImmutablePair<ChunkPosition, ChunkData>>> nextRegionFuture = createRegionDataFuture.apply(regionPositions[0], regionParsingDataArray);

      for (int i = 0; i < regionPositions.length; i++) {
        RegionPosition regionPosition = regionPositions[i];

        if (loadedRegions.contains(regionPosition)) {
          continue;
        }
        loadedRegions.add(regionPosition);

        List<ObjectObjectImmutablePair<ChunkPosition, ChunkData>> chunkDataPairs;
        { // Get this data from active future, schedule next future
          try {
            chunkDataPairs = nextRegionFuture.get();

            //swap the arrays
            ChunkData[] temp = regionParsingDataArray;
            regionParsingDataArray = chunkLoadingDataArray;
            chunkLoadingDataArray = temp;
          } catch (InterruptedException | ExecutionException e) {
            throw new RuntimeException(e.getCause());
          }

          if (i + 1 < regionPositions.length) {
            nextRegionFuture = createRegionDataFuture.apply(regionPositions[i + 1], regionParsingDataArray);
          }
        }

        for (ObjectObjectImmutablePair<ChunkPosition, ChunkData> chunkDataPair : chunkDataPairs) {
          ChunkPosition cp = chunkDataPair.first();

          task.updateEta(target, done);
          done += 1;

          if (loadedChunks.contains(cp)) {
            continue;
          }
          loadedChunks.add(cp);

          ChunkData chunkData = chunkDataPair.second();
          boolean didLoadVisibleBlocksFromChunk = false;
          if (chunkData == null) {
            chunkData = EmptyChunkData.INSTANCE;
          }

          numChunks += 1;

          int wx0 = cp.x * 16; // Start of this chunk in world coordinates.
          int wz0 = cp.z * 16;
          BiomeData biomeData = chunkData.getBiomeData();
          ChunkBiomeBlendingHelper chunkBiomeHelper = new ChunkBiomeBlendingHelper();
          biomeBlendingHelper.put(cp, chunkBiomeHelper);

          if (use3dBiomes) {
            // We need to load biome data for the full height of the chunk
            // and not only limited to the sections where there are blocks
            // because it is possible that a neighboring chunks has blocks
            // that will observe the biome color (via biome blending)
            for (int y = chunkData.minY(); y < chunkData.maxY(); y++) {
              for (int cz = 0; cz < 16; ++cz) {
                int wz = cz + wz0;
                for (int cx = 0; cx < 16; ++cx) {
                  int wx = cx + wx0;
                  int biomePaletteIdx = biomeData.getBiome(cx, y, cz);
                  if (y != yMin) {
                    int biomeUnder = biomeData.getBiome(cx, y-1, cz);
                    if (biomeUnder != biomePaletteIdx) {
                      chunkBiomeHelper.addTransition(y);
                    }
                  }
                  biomePaletteIdxStructure.set(wx, y, wz, biomePaletteIdx);
                }
              }
            }
          } else {
            for (int cz = 0; cz < 16; ++cz) {
              int wz = cz + wz0;
              for (int cx = 0; cx < 16; ++cx) {
                int wx = cx + wx0;
                int biomePaletteIdx = biomeData.getBiome(cx, chunkData.minY(), cz); // TODO: add an option to set the biome sample height?
                biomePaletteIdxStructure.set(wx, chunkData.minY(), wz, biomePaletteIdx);
              }
            }
          }

          entities.loadEntitiesInChunk(this, chunkData);

          int yCubeMin = Math.floorDiv(yMin, 16);
          int yCubeMax = (yMax+15) / 16;
          for (int yCube = yCubeMin; yCube < yCubeMax; ++yCube) {
            // Reset the cubes
            Arrays.fill(cubeWorldBlocks, 1);
            for (int cy = 0; cy < 16; ++cy) { //Uses chunk min and max, rather than global - minor optimisation for pre1.13 worlds
              int y = yCube * 16 + cy;
              if (y < yMin || y >= yMax) {
                continue;
              }
              for (int cz = 0; cz < 16; ++cz) {
                int z = cz + cp.z * 16 - origin.z;
                for (int cx = 0; cx < 16; ++cx) {
                  int x = cx + cp.x * 16 - origin.x;

                  int cubeIndex = (cz * 16 + cy) * 16 + cx;

                  // Change the type of hidden blocks to ANY_TYPE
                  boolean onEdge = y <= yMin || y >= yMax - 1 || chunkData.isBlockOnEdge(cx, y, cz);
                  boolean isHidden = !onEdge
                      && palette.get(chunkData.getBlockAt(cx + 1, y, cz)).opaque
                      && palette.get(chunkData.getBlockAt(cx - 1, y, cz)).opaque
                      && palette.get(chunkData.getBlockAt(cx, y + 1, cz)).opaque
                      && palette.get(chunkData.getBlockAt(cx, y - 1, cz)).opaque
                      && palette.get(chunkData.getBlockAt(cx, y, cz + 1)).opaque
                      && palette.get(chunkData.getBlockAt(cx, y, cz - 1)).opaque;

                  if (isHidden) {
                    cubeWorldBlocks[cubeIndex] = Octree.ANY_TYPE;
                  } else {
                    int currentBlock = chunkData.getBlockAt(cx, y, cz);
                    int octNode = currentBlock;
                    Block block = palette.get(currentBlock);

                    if (block.isBiomeDependant()) {
                      chunkBiomeHelper.makeBiomeRelevant(y);
                    }

                    if (block.hasEntities()) {
                      Vector3 position = new Vector3(cx + cp.x * 16, y, cz + cp.z * 16);
                      Collection<Entity> entitiesFromBlock = block.createEntities(position);

                      for (Entity entity : entitiesFromBlock) {
                        if (entities.shouldLoad(entity)) {
                          if (entity instanceof Poseable) {
                            entities.addActor(entity);
                          } else {
                            entities.addEntity(entity);
                            if (emitterGrid != null) {
                              for (Grid.EmitterPosition emitterPos : entity.getEmitterPosition()) {
                                emitterPos.x -= origin.x;
                                emitterPos.y -= origin.y;
                                emitterPos.z -= origin.z;
                                emitterGrid.addEmitter(emitterPos);
                              }
                            }
                          }
                        }
                      }

                      if (block.isReplacedByEntities()) {
                        if (block.isWaterlogged()) {
                          block = palette.water;
                          octNode = palette.waterId;
                        } else {
                          block = Air.INSTANCE;
                          octNode = palette.airId;
                        }
                      }
                    }

                    if (block.isWater()) {
                      octNode = palette.waterId;
                      if (y + 1 < yMax) {
                        if (palette.get(chunkData.getBlockAt(cx, y + 1, cz)).isWaterFilled()) {
                          octNode = palette.getWaterId(0, 1 << Water.FULL_BLOCK_DATA);
                        }
                      }

                      if (!onEdge) {
                        // Perform water computation now for water blocks that are not on th edge of the chunk
                        // Test if the block has not already be marked as full
                        if (((Water) palette.get(octNode)).data == 0) {
                          int level0 = 8 - ((Water) block).level;
                          int cornerSW = level0;
                          int cornerSE = level0;
                          int cornerNE = level0;
                          int cornerNW = level0;

                            // west
                            int level = Chunk.waterLevelAt(chunkData, palette, cx - 1, y, cz, level0);
                            cornerNW += level;
                            cornerSW += level;

                            // south west
                            level = Chunk.waterLevelAt(chunkData, palette, cx - 1, y, cz + 1, level0);
                            cornerSW += level;

                            // south
                            level = Chunk.waterLevelAt(chunkData, palette, cx, y, cz + 1, level0);
                            cornerSW += level;
                            cornerSE += level;

                            // south east
                            level = Chunk.waterLevelAt(chunkData, palette, cx + 1, y, cz + 1, level0);
                            cornerSE += level;

                            // east
                            level = Chunk.waterLevelAt(chunkData, palette, cx + 1, y, cz, level0);
                            cornerSE += level;
                            cornerNE += level;

                            // north east
                            level = Chunk.waterLevelAt(chunkData, palette, cx + 1, y, cz - 1, level0);
                            cornerNE += level;

                            // north
                            level = Chunk.waterLevelAt(chunkData, palette, cx, y, cz - 1, level0);
                            cornerNE += level;
                            cornerNW += level;

                            // north west
                            level = Chunk.waterLevelAt(chunkData, palette, cx - 1, y, cz - 1, level0);
                            cornerNW += level;

                          cornerSW = Math.min(7, 8 - (cornerSW / 4));
                          cornerSE = Math.min(7, 8 - (cornerSE / 4));
                          cornerNE = Math.min(7, 8 - (cornerNE / 4));
                          cornerNW = Math.min(7, 8 - (cornerNW / 4));
                          octNode = palette.getWaterId(((Water) block).level,
                              (cornerSW << WaterModel.CORNER_SW)
                                  | (cornerSE << WaterModel.CORNER_SE)
                                  | (cornerNE << WaterModel.CORNER_NE)
                                  | (cornerNW << WaterModel.CORNER_NW));
                        }
                      } else {
                        // Water computation for water blocks on the edge of a chunk is done by the OctreeFinalizer but we need the water level information
                        octNode = palette.getWaterId(((Water) block).level, 0);
                      }
                    } else if (y + 1 < yMax && block instanceof Lava) {
                      if (palette.get(chunkData.getBlockAt(cx, y + 1, cz)) instanceof Lava) {
                        octNode = palette.getLavaId(0, 1 << Water.FULL_BLOCK_DATA);
                      } else if (!onEdge) {
                        // Compute lava level for blocks not on edge
                        Lava lava = (Lava) block;
                        int level0 = 8 - lava.level;
                        int cornerSW = level0;
                        int cornerSE = level0;
                        int cornerNE = level0;
                        int cornerNW = level0;

                        // west
                        int level = Chunk.lavaLevelAt(chunkData, palette, cx - 1, y, cz, level0);
                        cornerNW += level;
                        cornerSW += level;

                        // south west
                        level = Chunk.lavaLevelAt(chunkData, palette, cx - 1, y, cz + 1, level0);
                        cornerSW += level;

                        // south
                        level = Chunk.lavaLevelAt(chunkData, palette, cx, y, cz + 1, level0);
                        cornerSW += level;
                        cornerSE += level;

                        // south east
                        level = Chunk.lavaLevelAt(chunkData, palette, cx + 1, y, cz + 1, level0);
                        cornerSE += level;

                        // east
                        level = Chunk.lavaLevelAt(chunkData, palette, cx + 1, y, cz, level0);
                        cornerSE += level;
                        cornerNE += level;

                        // north east
                        level = Chunk.lavaLevelAt(chunkData, palette, cx + 1, y, cz - 1, level0);
                        cornerNE += level;

                        // north
                        level = Chunk.lavaLevelAt(chunkData, palette, cx, y, cz - 1, level0);
                        cornerNE += level;
                        cornerNW += level;

                        // north west
                        level = Chunk.lavaLevelAt(chunkData, palette, cx - 1, y, cz - 1, level0);
                        cornerNW += level;

                        cornerSW = Math.min(7, 8 - (cornerSW / 4));
                        cornerSE = Math.min(7, 8 - (cornerSE / 4));
                        cornerNE = Math.min(7, 8 - (cornerNE / 4));
                        cornerNW = Math.min(7, 8 - (cornerNW / 4));
                        octNode = palette.getLavaId(
                            lava.level,
                            (cornerSW << WaterModel.CORNER_SW)
                                | (cornerSE << WaterModel.CORNER_SE)
                                | (cornerNE << WaterModel.CORNER_NE)
                                | (cornerNW << WaterModel.CORNER_NW)
                        );
                      }
                    }
                    cubeWorldBlocks[cubeIndex] = octNode;

                    if (emitterGrid != null && block.emittance > 1e-4) {
                      // X and Z are Chunky position but Y is world position
                      emitterGrid.addEmitter(new Grid.EmitterPosition(x, y - origin.y, z, block));
                    }

                    didLoadVisibleBlocksFromChunk = didLoadVisibleBlocksFromChunk || !block.invisible;
                  }
                }
              }
            }
            worldOctree.setCube(4, cubeWorldBlocks, cp.x*16 - origin.x, yCube*16 - origin.y, cp.z*16 - origin.z);
          }

          // Block entities are also called "tile entities". These are extra bits of metadata
          // about certain blocks or entities.
          // Block entities are loaded after the base block data so that metadata can be updated.
          for (CompoundTag entityTag : chunkData.getTileEntities()) {
            int y = entityTag.get("y").intValue(0);
            if (y >= yMin && y < yMax) {
              int x = entityTag.get("x").intValue(0) - wx0; // Chunk-local coordinates.
              int z = entityTag.get("z").intValue(0) - wz0;
              if (x < 0 || x > 15 || z < 0 || z > 15) {
                // Block entity is out of range (bad chunk data?), ignore it
                continue;
              }
              Block block = palette.get(chunkData.getBlockAt(x, y, z));
              // Metadata is the old block data (to be replaced in future Minecraft versions?).
              Vector3 position = new Vector3(x + wx0, y, z + wz0);
              if (block.isModifiedByBlockEntity()) {
                Tag newTag = block.getNewTagWithBlockEntity(palette.getBlockSpec(chunkData.getBlockAt(x, y, z)).tag(), entityTag);
                if (newTag != null) {
                  int id = palette.put(newTag);
                  block = palette.get(id);
                  chunkData.setBlockAt(x, y, z, id);
                  worldOctree.set(id, cp.x * 16 + x - origin.x, y - origin.y, cp.z * 16 + z - origin.z);
                  didLoadVisibleBlocksFromChunk = didLoadVisibleBlocksFromChunk || !block.invisible;
                }
              }
              if (block.isBlockEntity()) {
                Entity blockEntity = block.createBlockEntity(position, entityTag);
                if (blockEntity == null) {
                  continue;
                }

                if (entities.shouldLoad(blockEntity)) {
                  if (blockEntity instanceof Poseable) {
                    entities.addActor(blockEntity);
                  } else {
                    entities.addEntity(blockEntity);
                    if (emitterGrid != null) {
                      for (Grid.EmitterPosition emitterPos : blockEntity.getEmitterPosition()) {
                        emitterPos.x -= origin.x;
                        emitterPos.y -= origin.y;
                        emitterPos.z -= origin.z;
                        emitterGrid.addEmitter(emitterPos);
                      }
                    }
                  }
                }
              }
            }
          }

          if (!chunkData.isEmpty() && didLoadVisibleBlocksFromChunk) {
            nonEmptyChunks.add(cp);
            if (dimension.getChunk(cp).getVersion() == ChunkVersion.PRE_FLATTENING) {
              legacyChunks.add(cp);
            }
          }
        }
      }
      executor.shutdown();
    }

    entities.finalizeLoading();
    palette.unsynchronize();

    try (TaskTracker.Task task = taskTracker.task("(4/7) Finalizing octree")) {

      worldOctree.startFinalization();

      int done = 0;
      int target = nonEmptyChunks.size();

      for (ChunkPosition cp : nonEmptyChunks) {
//        TODO: make this less special cased in some way, having 2 ifs for biomeBlending and use3dBiomes is quite awful to read and maintain

//        Finalize grass and foliage textures.
//        3x3 box blur.
        ChunkBiomeBlendingHelper chunkBiomeHelper = biomeBlendingHelper.get(cp);
        boolean biomeUsed = chunkBiomeHelper.isBiomeUsed();
        if (biomeBlendingRadius > 0) {
          if (use3dBiomes) {
            ChunkBiomeBlendingHelper[] neighboringChunks = new ChunkBiomeBlendingHelper[]{
              biomeBlendingHelper.get(new ChunkPosition(cp.x - 1, cp.z - 1)),
              biomeBlendingHelper.get(new ChunkPosition(cp.x - 1, cp.z)),
              biomeBlendingHelper.get(new ChunkPosition(cp.x - 1, cp.z + 1)),
              biomeBlendingHelper.get(new ChunkPosition(cp.x, cp.z - 1)),
              biomeBlendingHelper.get(new ChunkPosition(cp.x, cp.z + 1)),
              biomeBlendingHelper.get(new ChunkPosition(cp.x + 1, cp.z - 1)),
              biomeBlendingHelper.get(new ChunkPosition(cp.x + 1, cp.z)),
              biomeBlendingHelper.get(new ChunkPosition(cp.x + 1, cp.z + 1))
            };

            int[] combinedBiomeTransitions = chunkBiomeHelper.combineAndTrimTransitions(neighboringChunks, biomeBlendingRadius);

            // When doing 3D blur we use the list of (vertical) biome transition
            // in the chunk or in neighboring ones
            // If there is no transition, a 2D blur is enough, otherwise we only
            // need to compute the colors around the transitions

            // For example, if loading from y=0 to y=200 with a biome transition at y=20
            // and another one at y=50 and with a blur radius of 2 (5*5*5 box)
            // We can compute a 2D blur at y=0 and use those color for up to y=17
            // For y in [18, 21] we need to compute the real 3D blur (because of the biome transition
            // at y=20 and the blur radius of 2)
            // Then we can compute the 2D blur at y=22 and use those colors for up to y=47
            // And so on, 3D blur for y in [48, 51] and 2D blur for y in [52,200]

            // As such, in spirit every transition make us compute an additional 16*16*(2*biomeBlendingRadius) 3D blur
            // and a 16*16 2D blur (that can be combined in a 16*16*(2*biomeBlendingRadius+1) 3D blur)
            // (ignoring cases where transition are close to one another which are handled by the code)

            // Note that having a single (x, y) column that effectively has a biome transition
            // in the chunk are a neighboring chunk causes us to compute the 3D blur for the whole 16*16
            // vertical slice of the chunk. Because vertical biome transition are pretty rare,
            // that's probably ok.
            int nextY = chunkBiomeHelper.getyMinBiomeRelevant();

            for(int i = 0; i < combinedBiomeTransitions.length; ++i) {
              int transition = combinedBiomeTransitions[i];
              if(nextY < transition - biomeBlendingRadius) {
                // Do a 2d blur to fill up to the height affected by the transition
                BiomeBlendingUtility.chunk2DBlur(
                  cp,
                  biomeBlendingRadius,
                  nextY,
                  transition - biomeBlendingRadius,
                  origin,
                  biomePaletteIdxStructure,
                  biomePalette,
                  nonEmptyChunks,
                  grassTexture,
                  foliageTexture,
                  dryFoliageTexture,
                  waterTexture);
                nextY = transition - biomeBlendingRadius;
              }

              // Do a 3D blur to fill the next 2*biomeBlendingRadius layers
              // or more if the next transition is close by, in which case
              // both transition (or even more) are handled by a bigger 3D blur
              int maxYWorkedOn = transition + biomeBlendingRadius;
              while(i < combinedBiomeTransitions.length - 1 && maxYWorkedOn >= combinedBiomeTransitions[i + 1] - biomeBlendingRadius) {
                // Extends the 3D blur to enclose the next transition as well
                maxYWorkedOn = combinedBiomeTransitions[i + 1] + biomeBlendingRadius;
                ++i;
              }
              int maxYWorkedOnClamped = Math.min(maxYWorkedOn, chunkBiomeHelper.getyMaxBiomeRelevant());
              BiomeBlendingUtility.chunk3DBlur(
                cp,
                biomeBlendingRadius,
                nextY,
                maxYWorkedOnClamped + 1,
                origin,
                biomePaletteIdxStructure,
                biomePalette,
                nonEmptyChunks,
                grassTexture,
                foliageTexture,
                dryFoliageTexture,
                waterTexture);
              nextY = maxYWorkedOnClamped + 1;
            }

            // Last 2D blur that extent up to the top
            if(nextY <= chunkBiomeHelper.getyMaxBiomeRelevant()) {
              BiomeBlendingUtility.chunk2DBlur(
                cp,
                biomeBlendingRadius,
                nextY,
                chunkBiomeHelper.getyMaxBiomeRelevant() + 1,
                origin,
                biomePaletteIdxStructure,
                biomePalette,
                nonEmptyChunks,
                grassTexture,
                foliageTexture,
                dryFoliageTexture,
                waterTexture);
            }
          } else {
            BiomeBlendingUtility.chunk2DBlur(
              cp,
              biomeBlendingRadius,
              0, 1,
              origin,
              biomePaletteIdxStructure,
              biomePalette,
              nonEmptyChunks,
              grassTexture,
              foliageTexture,
              dryFoliageTexture,
              waterTexture);
          }
        } else {
          if(use3dBiomes) {
            for(int sectionY = yMin >> 4; sectionY < (yMax - 1 >> 4) + 1; sectionY++) {
              for(int y = 0; y < 16; y++) {
                int wy = sectionY * 16 + y;
                for(int x = 0; x < 16; ++x) {
                  int wx = cp.x * Chunk.X_MAX + x;
                  for(int z = 0; z < 16; ++z) {
                    int wz = cp.z * Chunk.Z_MAX + z;

                    int id = biomePaletteIdxStructure.get(wx, wy, wz);

                    Biome biome = biomePalette.get(id);
                    if (biomeUsed) {
                      grassTexture.set(cp.x * 16 + x - origin.x, sectionY * 16 + y - origin.y, cp.z * 16 + z - origin.z, biome.grassColorLinear);
                      foliageTexture.set(cp.x * 16 + x - origin.x, sectionY * 16 + y - origin.y, cp.z * 16 + z - origin.z, biome.foliageColorLinear);
                      dryFoliageTexture.set(cp.x * 16 + x - origin.x, sectionY * 16 + y - origin.y, cp.z * 16 + z - origin.z, biome.dryFoliageColorLinear);
                    }
                    // the water texture is used to check for loaded chunks and tint the water plane, so we always need that one
                    waterTexture.set(cp.x * 16 + x - origin.x, sectionY * 16 + y - origin.y, cp.z * 16 + z - origin.z, biome.waterColorLinear);
                  }
                }
              }
            }
          } else {
            for(int x = 0; x < 16; ++x) {
              int wx = cp.x * 16 + x;
              for(int z = 0; z < 16; ++z) {
                int wz = cp.z * 16 + z;

                int id = biomePaletteIdxStructure.get(wx, 0, wz);
                Biome biome = biomePalette.get(id);
                if (biomeUsed) {
                  grassTexture.set(cp.x * 16 + x - origin.x, 0, cp.z * 16 + z - origin.z, biome.grassColorLinear);
                  foliageTexture.set(cp.x * 16 + x - origin.x, 0, cp.z * 16 + z - origin.z, biome.foliageColorLinear);
                  dryFoliageTexture.set(cp.x * 16 + x - origin.x, 0, cp.z * 16 + z - origin.z, biome.dryFoliageColorLinear);
                }
                // the water texture is used to check for loaded chunks and tint the water plane, so we always need that one
                waterTexture.set(cp.x * 16 + x - origin.x, 0, cp.z * 16 + z - origin.z, biome.waterColorLinear);
              }
            }
          }
        }
        OctreeFinalizer.finalizeChunk(worldOctree, palette, loadedChunks, origin, cp, yMin, yMax);
        if (legacyChunks.contains(cp)) {
          LegacyBlocksFinalizer
              .finalizeChunk(worldOctree, palette, origin, cp, yMin, yMax);
        }
        task.updateEta(target, done);
        done += 1;

        grassTexture.compact();
        foliageTexture.compact();
        dryFoliageTexture.compact();
        waterTexture.compact();
      }

      worldOctree.endFinalization();

      grassTexture.endFinalization();
      foliageTexture.endFinalization();
      dryFoliageTexture.endFinalization();
      waterTexture.endFinalization();
    }

    entities.loadDataFromOctree(worldOctree, palette, origin);

    if (emitterGrid != null)
      emitterGrid.prepare();

    chunks = loadedChunks;
    camera.setWorldSize(1 << worldOctree.getDepth());
    try (TaskTracker.Task task = taskTracker.task("(5/7) Building world BVH")) {
      buildBvh(task);
    }
    try (TaskTracker.Task task = taskTracker.task("(6/7) Building actor BVH")) {
      buildActorBvh(task);
    }
    try (TaskTracker.Task task = taskTracker.task("(7/7) Building fog BVH")) {
      buildFogVolumeBVH(task);
    }
    Log.info(String.format("Loaded %d chunks", numChunks));

    importMaterials();

    if (palette != null) {
      Set<String> unsupported = palette.getUnsupportedBlocks();
      if (!unsupported.isEmpty()) {
        Log.warn("Unsupported blocks found: " + String.join(", ", unsupported)
            + ". Consider updating Chunky or check https://github.com/chunky-dev/chunky/labels/minecraft for known issues.");
      }
    }

    isLoading = false;
  }

  private void buildBvh(TaskTracker.Task task) {
    entities.buildBvh(task, origin);
  }

  private void buildActorBvh(TaskTracker.Task task) {
    entities.buildActorBvh(task, origin);
  }

  /**
   * Rebuild the actors and the other blocks bounding volume hierarchy.
   */
  public void rebuildBvh() {
    buildBvh(TaskTracker.Task.NONE);
    buildActorBvh(TaskTracker.Task.NONE);
    refresh();
  }

  /**
   * Rebuild the actors bounding volume hierarchy.
   */
  public void rebuildActorBvh() {
    buildActorBvh(TaskTracker.Task.NONE);
    refresh();
  }

  private int calculateOctreeOrigin(Map<RegionPosition, List<ChunkPosition>> chunksToLoadByRegion, boolean centerOctree) {
    int xmin = Integer.MAX_VALUE;
    int xmax = Integer.MIN_VALUE;
    int zmin = Integer.MAX_VALUE;
    int zmax = Integer.MIN_VALUE;
    for (List<ChunkPosition> chunkPositions : chunksToLoadByRegion.values()) {
      for (ChunkPosition cp : chunkPositions) {
        if (cp.x < xmin) {
          xmin = cp.x;
        }
        if (cp.x > xmax) {
          xmax = cp.x;
        }
        if (cp.z < zmin) {
          zmin = cp.z;
        }
        if (cp.z > zmax) {
          zmax = cp.z;
        }
      }
    }

    xmax += 1;
    zmax += 1;
    xmin *= 16;
    xmax *= 16;
    zmin *= 16;
    zmax *= 16;

    int requiredDepth;
    if(centerOctree) { // legacy codepath (for octree data version 5 and below).
      int maxDimension = Math.max(yMax - yMin, Math.max(xmax - xmin, zmax - zmin));
      requiredDepth = QuickMath.log2(QuickMath.nextPow2(maxDimension));

      int xroom = (1 << requiredDepth) - (xmax - xmin);
      int yroom = (1 << requiredDepth) - (yMax - yMin);
      int zroom = (1 << requiredDepth) - (zmax - zmin);

      origin.set(xmin - xroom / 2, -yroom / 2, zmin - zroom / 2);
    } else {
      // The yMin of the octree is being rounded down to the nearest multiple of 16 in an effort to increase the
      // performance of Octree#setCube by keeping octree nodes aligned to ChunkSections within a chunk.
      // This does result in slightly larger octrees (up to 15 blocks taller) than required in scenes where the
      // loaded area is taller than it is wide.
      int yMin16 = prevMul16(yMin);

      int maxDimension = Math.max(yMax - yMin16, Math.max(xmax - xmin, zmax - zmin));
      requiredDepth = QuickMath.log2(QuickMath.nextPow2(maxDimension));

      origin.set(xmin, yMin16, zmin);
    }
    return requiredDepth;
  }

  /**
   * @return <code>true</code> if the scene has loaded chunks
   */
  public synchronized boolean haveLoadedChunks() {
    return !chunks.isEmpty();
  }

  /**
   * Calculate a camera position centered above all loaded chunks.
   *
   * @return The calculated camera position
   */
  public Vector3 calcCenterCamera() {
    if (chunks.isEmpty()) {
      return new Vector3(0, 128, 0);
    }

    int xmin = Integer.MAX_VALUE;
    int xmax = Integer.MIN_VALUE;
    int zmin = Integer.MAX_VALUE;
    int zmax = Integer.MIN_VALUE;
    for (ChunkPosition cp : chunks) {
      if (cp.x < xmin) {
        xmin = cp.x;
      }
      if (cp.x > xmax) {
        xmax = cp.x;
      }
      if (cp.z < zmin) {
        zmin = cp.z;
      }
      if (cp.z > zmax) {
        zmax = cp.z;
      }
    }
    xmax += 1;
    zmax += 1;
    xmin *= 16;
    xmax *= 16;
    zmin *= 16;
    zmax *= 16;
    int xcenter = (xmax + xmin) / 2;
    int zcenter = (zmax + zmin) / 2;
    int ycenter = (yMax + yMin) / 2;
    for (int y = Math.min(ycenter+127, yMax); y >= Math.max(ycenter-128, yMin); --y) {
      Block block = worldOctree.getBlock(xcenter - origin.x, y - origin.y, zcenter - origin.z,
          palette);
      if (block != Void.INSTANCE && block != Air.INSTANCE) {
        return new Vector3(xcenter, y + 5, zcenter);
      }
    }
    return new Vector3(xcenter, 128, zcenter);
  }

  /**
   * Set the biome colors flag.
   */
  public void setBiomeColorsEnabled(boolean value) {
    if (value != biomeColors) {
      biomeColors = value;
      refresh();
    }
  }

  public void setBiomeBlendingRadius(int value) {
    if (value != biomeBlendingRadius) {
      biomeBlendingRadius = value;
      refresh();
    }
  }

  /**
   * Center the camera over the loaded chunks
   */
  public synchronized void moveCameraToCenter() {
    camera.setPosition(calcCenterCamera());
  }

  /**
   * @return The name of this scene
   */
  public String name() {
    return name;
  }

  /**
   * Start rendering. This wakes up threads waiting on a scene
   * state change, even if the scene state did not actually change.
   */
  public synchronized void startHeadlessRender() {
    mode = RenderMode.RENDERING;
    notifyAll();
  }

  /**
   * @return <code>true</code> if the rendering of this scene should be
   * restarted
   */
  public boolean shouldRefresh() {
    return resetReason.shouldRerender();
  }

  /**
   * Start rendering the scene.
   */
  public synchronized void startRender() {
    if (mode == RenderMode.PAUSED) {
      mode = RenderMode.RENDERING;
      notifyAll();
    } else if (mode != RenderMode.RENDERING) {
      mode = RenderMode.RENDERING;
      refresh();
    }
  }

  /**
   * Pause the renderer.
   */
  public synchronized void pauseRender() {
    mode = RenderMode.PAUSED;

    // Wake up threads in awaitSceneStateChange().
    notifyAll();
  }

  /**
   * Halt the rendering process.
   * Puts the renderer back in preview mode.
   */
  public synchronized void haltRender() {
    if (mode != RenderMode.PREVIEW) {
      mode = RenderMode.PREVIEW;
      resetReason = ResetReason.MODE_CHANGE;
      forceReset = true;
      refresh();
    }
  }

  /**
   * @return <code>true</code> if biome colors are enabled
   */
  public boolean biomeColorsEnabled() {
    return biomeColors;
  }

  public int biomeBlendingRadius() {
    return biomeBlendingRadius;
  }

  /**
   * Set the recursive ray depth limit
   */
  public synchronized void setRayDepth(int value) {
    value = Math.max(1, value);
    if (rayDepth != value) {
      rayDepth = value;
      PersistentSettings.setRayDepth(rayDepth);
      refresh();
    }
  }

  /**
   * @return Recursive ray depth limit
   */
  public int getRayDepth() {
    return rayDepth;
  }

  /**
   * Clear the scene refresh flag
   */
  synchronized public void clearResetFlags() {
    resetReason = ResetReason.NONE;
    forceReset = false;
  }

  /**
   * Trace a ray in the Octree towards the current view target.
   * The ray is displaced to the target position if it hits something.
   *
   * <p>The view target is defined by the current camera state.
   *
   * @return {@code true} if the ray hit something
   */
  public boolean traceTarget(Ray ray, IntersectionRecord intersectionRecord) {
    camera.getTargetDirection(ray);
    ray.o.x -= origin.x;
    ray.o.y -= origin.y;
    ray.o.z -= origin.z;
    ray.setCurrentMedium(getWorldMaterial(ray));
    while (true) {
      IntersectionRecord intersectionTest = new IntersectionRecord();
      if (!intersect(ray, intersectionTest, null)) {
        break;
      } else if (!intersectionTest.material.isSameMaterial(ray.getCurrentMedium()) && intersectionTest.color.w > Constants.EPSILON) {
        ray.o.scaleAdd((intersectionTest.distance), ray.d);
        intersectionRecord.material = intersectionTest.material;
        intersectionRecord.setNormal(intersectionTest.n);
        intersectionRecord.distance = intersectionTest.distance;
        return true;
      } else {
        ray.o.scaleAdd((intersectionTest.distance + Constants.OFFSET), ray.d);
        if (!intersectionTest.material.isSameMaterial(ray.getCurrentMedium())) {
          ray.setCurrentMedium(intersectionTest.material);
        }
      }
    }
    return false;
  }

  /**
   * Perform auto focus.
   */
  public void autoFocus() {
    camera.autoFocus(this::traceTarget);
  }

  /**
   * Find the current camera target position.
   *
   * @return {@code null} if the camera is not aiming at some intersectable object
   */
  public Vector3 getTargetPosition() {
    Ray ray = new Ray();
    IntersectionRecord intersectionRecord = new IntersectionRecord();
    if (!traceTarget(ray, intersectionRecord)) {
      return null;
    } else {
      Vector3 target = new Vector3(ray.o);
      target.add(origin.x, origin.y, origin.z);
      return target;
    }
  }

  public Material getTargetMaterial(double x, double y) {
    Ray ray = new Ray();

    camera.calcViewRay(ray, x, y);
    ray.o.x -= origin.x;
    ray.o.y -= origin.y;
    ray.o.z -= origin.z;
    ray.setCurrentMedium(getWorldMaterial(ray));

    IntersectionRecord intersectionRecord = new IntersectionRecord();
    if (intersect(ray, intersectionRecord, null)) {
      return intersectionRecord.material;
    } else {
      return Air.INSTANCE;
    }
  }

  public Vector3 getTargetColor(double x, double y) {
    Ray ray = new Ray();

    camera.calcViewRay(ray, x, y);
    ray.o.x -= origin.x;
    ray.o.y -= origin.y;
    ray.o.z -= origin.z;
    ray.setCurrentMedium(getWorldMaterial(ray));

    IntersectionRecord intersectionRecord = new IntersectionRecord();
    if (!intersect(ray, intersectionRecord, null)) {
      sky.intersect(ray, intersectionRecord);
    }
    return intersectionRecord.color.toVec3();
  }

  /**
   * @return World origin in the Octree
   */
  public Vector3i getOrigin() {
    return origin;
  }

  /**
   * Set the scene name.
   */
  public void setName(String newName) {
    newName = AsynchronousSceneManager.sanitizedSceneName(newName);
    if (!newName.isEmpty()) {
      name = newName;
    }
  }

  /**
   * @return The current postprocessing filter
   */
  public List<PostProcessingFilter> getPostprocessingFilters() {
    return new ArrayList<>(postprocessingFilters);
  }

  /**
   * Add a postprocessing filter
   *
   * @param p The new postprocessing filter
   */
  public synchronized void addPostprocessingFilter(PostProcessingFilter p) {
    postprocessingFilters.add(p);
    if (mode == RenderMode.PREVIEW) {
      // Don't interrupt the render if we are currently rendering.
      refresh();
    }
  }

  public synchronized void removePostprocessingFilter(int index) {
    if (index < postprocessingFilters.size()) {
      postprocessingFilters.remove(index);
    }
    if (mode == RenderMode.PREVIEW) {
      // Don't interrupt the render if we are currently rendering.
      refresh();
    }
  }

  /**
   * @return The current emitter intensity
   */
  public double getEmitterIntensity() {
    return emitterIntensity;
  }

  /**
   * Set the emitter intensity.
   */
  public void setEmitterIntensity(double value) {
    emitterIntensity = value;
    refresh();
  }

  /**
   * @return The current emitter mapping exponent
   */
  public double getEmitterMappingExponent() {
    return emitterMappingExponent;
  }

  /**
   * Set the emitter mapping exponent.
   */
  public void setEmitterMappingExponent(double value) {
    emitterMappingExponent = value;
    refresh();
  }

  /**
   * @return The current emitter mapping type.
   */
  public EmitterMappingType getEmitterMappingType() {
    return emitterMappingType;
  }

  /**
   * Set the emitter mapping type.
   */
  public void setEmitterMappingType(EmitterMappingType value) {
    emitterMappingType = value;
    refresh();
  }

  /**
   * Set the transparent sky option.
   */
  public void setTransparentSky(boolean value) {
    if (value != transparentSky) {
      transparentSky = value;
      refresh();
    }
  }

  /**
   * @return {@code true} if transparent sky is enabled
   */
  public boolean transparentSky() {
    return transparentSky;
  }

  /**
   * Set the water world mode option.
   */
  public void setWaterPlaneEnabled(boolean enabled) {
    if (enabled != waterPlaneEnabled) {
      waterPlaneEnabled = enabled;
      refresh();
    }
  }

  /**
   * @return {@code true} if the water world mode is enabled
   */
  public boolean isWaterPlaneEnabled() {
    return waterPlaneEnabled;
  }

  /**
   * Set the water world mode ocean height.
   */
  public void setWaterPlaneHeight(double height) {
    if (height != waterPlaneHeight) {
      waterPlaneHeight = height;
      refresh();
    }
  }

  /**
   * @return The water world mode ocean height
   */
  public double getWaterPlaneHeight() {
    return waterPlaneHeight;
  }
  /**
   * @return The effective water world mode ocean height influenced by waterPlaneOffsetEnabled
   */
  public double getEffectiveWaterPlaneHeight() {
    if(waterPlaneOffsetEnabled) {
      return waterPlaneHeight - WaterModel.TOP_BLOCK_GAP;
    } else {
      return waterPlaneHeight;
    }
  }

  /**
   * Set the water world mode height offset option.
   */
  public void setWaterPlaneOffsetEnabled(boolean enabled) {
    if (enabled != waterPlaneOffsetEnabled) {
      waterPlaneOffsetEnabled = enabled;
      refresh();
    }
  }

  /**
   * @return {@code true} if the water world mode height offset is enabled
   */
  public boolean isWaterPlaneOffsetEnabled() {
    return waterPlaneOffsetEnabled;
  }

  public void setWaterPlaneChunkClip(boolean enabled) {
    if (enabled != waterPlaneChunkClip) {
      waterPlaneChunkClip = enabled;
      refresh();
    }
  }

  /**
   * Check if water plane chunk clipping is enabled. If so, the water plane is hidden in loaded
   * chunks (i.e. it is ignored inside of loaded chunks).
   * @return {@code true} if the water plane chunk clipping is enabled
   */
  public boolean getWaterPlaneChunkClip() {
    return waterPlaneChunkClip;
  }

  /**
   * @return the dumpFrequency
   */
  public int getDumpFrequency() {
    return dumpFrequency;
  }

  /**
   * @param value the dumpFrequency to set, if value is zero then render dumps
   *              are disabled
   */
  public void setDumpFrequency(int value) {
    value = Math.max(0, value);
    if (value != dumpFrequency) {
      dumpFrequency = value;
    }
  }

  /**
   * @return the saveDumps
   */
  public boolean shouldSaveDumps() {
    return dumpFrequency > 0;
  }

  /**
   * Copy scene state that does not require a render restart.
   *
   * @param other scene to copy transient state from.
   */
  public synchronized void copyTransients(Scene other) {
    name = other.name;
    postprocessingFilters = other.postprocessingFilters;
    exposure = other.exposure;
    dumpFrequency = other.dumpFrequency;
    saveSnapshots = other.saveSnapshots;
    sppTarget = other.sppTarget;
    branchCount = other.branchCount;
    rayDepth = other.rayDepth;
    mode = other.mode;
    pictureExportFormat = other.pictureExportFormat;
    cameraPresets = other.cameraPresets;
    camera.copyTransients(other.camera);
    finalizeBuffer = other.finalizeBuffer;
    animationTime = other.animationTime;
    additionalData = other.additionalData;
  }

  /**
   * @return The target SPP
   */
  public int getTargetSpp() {
    return sppTarget;
  }

  /**
   * @param value Target SPP value
   */
  public void setTargetSpp(int value) {
    sppTarget = value;
  }

  /**
   * @return The "nominal" value of the branch count.
   */
  public int getBranchCount() {
      return branchCount;
  }

  /**
   * Usually the same as getBranchCount, but reduces branch count to 1 for first few SPP.
   *
   * @return The current "true" branch count
   */
  public int getCurrentBranchCount() {
    if(spp < branchCount) {
      if(spp <= Math.sqrt(branchCount)) { // This is arbitrary, but should be a good compromise in most cases
        return 1;
      } else {
        return branchCount - spp;
      }
    } else {
      return branchCount;
    }
  }

  /**
   * @param value Branch count value
   */
  public void setBranchCount(int value) {
    branchCount = value;
  }

  /**
   * Change the canvas size for this scene. This will refresh
   * the scene and reinitialize the sample buffers if the
   * new canvas size is not identical to the current canvas size.
   */
  public synchronized void setCanvasSize(int canvasWidth, int canvasHeight) {
    if (canvasConfig.setSize(canvasWidth, canvasHeight)) {
      initBuffers();
      refresh();
    }
  }

  public synchronized void setCanvasCropSize(
    int canvasWidth, int canvasHeight,
    int fullWidth, int fullHeight,
    int cropX, int cropY
  ) {
    boolean changedBuffers = canvasConfig.setSize(canvasWidth, canvasHeight);
    boolean cropChanged = canvasConfig.setCropSize(fullWidth, fullHeight, cropX, cropY);
    if(changedBuffers) { 
      initBuffers();
    }
    if(changedBuffers || cropChanged) {
      refresh();
    }
  }

  /**
   * @deprecated use {@link CanvasConfig}
   */
  @Deprecated(forRemoval = true)
  public int canvasWidth() {
    return canvasConfig.getWidth();
  }

  /**
   * @deprecated use {@link CanvasConfig}
   */
  @Deprecated(forRemoval = true)
  public int canvasHeight() {
    return canvasConfig.getHeight();
  }

  /**
   * @deprecated use {@link CanvasConfig}
   */
  @Deprecated(forRemoval = true)
  public int getFullWidth() {
    return canvasConfig.getCropWidth();
  }

  /**
   * @deprecated use {@link CanvasConfig}
   */
  @Deprecated(forRemoval = true)
  public int getFullHeight() {
    return canvasConfig.getCropHeight();
  }

  /**
   * @deprecated use {@link CanvasConfig}
   */
  @Deprecated(forRemoval = true)
  public int getCropX() {
    return canvasConfig.getCropX();
  }

  /**
   * @deprecated use {@link CanvasConfig}
   */
  @Deprecated(forRemoval = true)
  public int getCropY() {
    return canvasConfig.getCropY();
  }

  /**
   * Save a snapshot
   */
  public void saveSnapshot(File directory, TaskTracker taskTracker) {
    if (directory == null) {
      Log.error("Can't save snapshot: bad output directory!");
      return;
    }
    String fileName = String.format("%s-%d%s", name, spp, pictureExportFormat.getExtension());
    File targetFile = new File(directory, fileName);
    if (!directory.exists()) {
      directory.mkdirs();
    }
    saveFrame(targetFile, taskTracker);
  }

  /**
   * Saves the current frame (e.g. as a PNG, TIFF, or PFM image), depending on this scene's outputMode.
   * Also see {@link #writeFrame(OutputStream, PictureExportFormat, TaskTracker)}
   */
  public synchronized void saveFrame(File targetFile, TaskTracker taskTracker) {
    saveFrame(targetFile, pictureExportFormat, taskTracker);
  }

  /**
   * Saves the current frame into a file.
   * Also see {@link #writeFrame(OutputStream, PictureExportFormat, TaskTracker)}
   */
  public synchronized void saveFrame(File targetFile, PictureExportFormat mode, TaskTracker taskTracker) {
    try (FileOutputStream out = new FileOutputStream(targetFile)) {
      writeFrame(out, mode, taskTracker);
    } catch (IOException e) {
      Log.warn("Failed to write file: " + targetFile.getAbsolutePath(), e);
    }
  }

  /**
   * Saves the current frame into the given output stream, using the given PictureExportFormat.
   * Side effects: This will compute the alpha channel if supported by the export format
   * and may apply post-processing if the scene has not been finalized yet.
   */
  public synchronized void writeFrame(OutputStream out, PictureExportFormat mode, TaskTracker taskTracker) throws IOException {
    if (transparentSky) {
      if (mode.getTransparencyType() == AlphaBuffer.Type.UNSUPPORTED) {
        Log.warn("You selected \"transparent sky\", but the selected picture format \"" + mode.getName() + "\" does not support alpha layers.\nUse a different format like PNG instead.");
      }
      alphaBuffer.computeAlpha(this, mode.getTransparencyType(), taskTracker);
    }
    if (mode.wantsPostprocessing() && !finalized) {
      postProcessFrame(taskTracker);
    }
    mode.write(out, this, taskTracker);
  }

  /**
   * Post-process all pixels in the current frame.
   *
   * <p>This is normally done by the render workers during rendering,
   * but in some cases a separate post-processing pass is needed.
   */
  public void postProcessFrame(TaskTracker.Task task) {
    List<PostProcessingFilter> filters;
    if (mode == RenderMode.PREVIEW) {
      filters = Collections.singletonList(PreviewFilter.INSTANCE);
    } else {
      filters = getPostprocessingFilters();
    }

    int width = canvasConfig.getWidth();
    int height = canvasConfig.getHeight();

    double[] intermediate = new double[samples.length];
    for (int i = 0; i < intermediate.length; i++) {
      intermediate[i] = samples[i] * FastMath.pow(2, exposure);
    }

    task.update(height, 0);
    AtomicInteger done = new AtomicInteger(0);

    for (PostProcessingFilter filter : filters) {
      filter.processFrame(width, height, intermediate);
    }

    Chunky.getCommonThreads()
      .submit(() ->
          // do rows in parallel
          IntStream.range(0, height).parallel()
            .forEach(y -> {
              double[] pixelBuffer = new double[3];

              int rowOffset = y * width;
              // columns will be processed sequential
              // TODO: SIMD support once Vector API is finalized
              for (int x = 0; x < width; x++) {
                int pixelOffset = (rowOffset + x) * 3;
                System.arraycopy(intermediate, pixelOffset, pixelBuffer, 0, 3);
                // TODO: extract clamping into own interface
                Arrays.setAll(pixelBuffer, k -> Math.min(1, pixelBuffer[k]));
                backBuffer.setPixel(x, y, ColorUtil.getRGB(pixelBuffer));
              }

              task.update(height, done.incrementAndGet());
            })
      ).join();

    task.update(height, done.incrementAndGet());

    finalized = true;
  }

  public void postProcessFrame(TaskTracker taskTracker) {
    try (TaskTracker.Task task = taskTracker.task("Finalizing frame")) {
      postProcessFrame(task);
    }
  }

  private synchronized void saveEmitterGrid(SceneIOProvider ioContext, TaskTracker taskTracker) {
    if (emitterGrid == null)
      return;

    String filename = name + ".emittergrid";
    // TODO Not save when unchanged?
    try (TaskTracker.Task task = taskTracker.task("Saving Grid")) {
      Log.info("Saving Grid " + filename);

      try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(ioContext.getSceneFileOutputStream(filename)))) {
        emitterGrid.store(out, this);
      } catch (IOException e) {
        Log.warn("Couldn't save Grid", e);
      }
    }
  }

  private synchronized void saveOctree(SceneIOProvider ioContext, TaskTracker taskTracker) {
    String fileName = name + ".octree2";
    if (ioContext.fileUnchangedSince(fileName, worldOctree.getTimestamp())) {
      Log.info("Skipping redundant Octree write");
      return;
    }
    try (TaskTracker.Task task = taskTracker.task("Saving octree", 2)) {
      task.update(1);
      Log.info("Saving octree " + fileName);

      boolean saved = false;
      try (DataOutputStream out = new DataOutputStream(new FastBufferedOutputStream(new GZIPOutputStream(ioContext.getSceneFileOutputStream(fileName))))) {
        OctreeFileFormat.store(out, worldOctree, palette, grassTexture, foliageTexture, dryFoliageTexture, waterTexture);
        saved = true;

        task.update(2);
        Log.info("Octree saved");
      } catch (IOException e) {
        Log.warn("Failed to save the octree", e);
      }

      if (saved) {
        worldOctree.setTimestamp(ioContext.fileTimestamp(fileName));
      }
    }
  }

  public synchronized void saveDump(SceneIOProvider ioContext, TaskTracker taskTracker) {
    File dumpFile = ioContext.getSceneFile(name + ".dump");
    Log.info("Saving render dump: " + dumpFile);
    try (FileOutputStream outputStream = new FileOutputStream(dumpFile)) {
      RenderDump.save(outputStream, this, taskTracker);
    } catch (IOException e) {
      Log.warn("Failed to save the render dump", e);
    }
    Log.info("Render dump saved: " + dumpFile);
  }

  private synchronized boolean loadEmitterGrid(SceneIOProvider ioContext, TaskTracker taskTracker) {
    String filename = name + ".emittergrid";
    try (TaskTracker.Task task = taskTracker.task("Loading grid")) {
      Log.info("Load grid " + filename);
      try (DataInputStream in = new DataInputStream(new FastBufferedInputStream(new GZIPInputStream(ioContext.getSceneFileInputStream(filename))))) {
        emitterGrid = Grid.load(in, this);
        return true;
      } catch (Exception e) {
        Log.info("Failed to load the grid", e);
        return false;
      }
    }
  }

  private synchronized boolean loadOctree(SceneIOProvider ioContext, TaskTracker taskTracker, Map<RegionPosition, List<ChunkPosition>> chunksToLoadByRegion) {
    String fileName = name + ".octree2";
    try (TaskTracker.Task task = taskTracker.task("(1/3) Loading octree", 2)) {
      task.update(1);
      Log.info("Loading octree " + fileName);

      long length = ioContext.getSceneFile(fileName).length();
      double progressScale = 1000.0 / length;
      task.update(1000, 0);

      try {
        long fileTimestamp = ioContext.fileTimestamp(fileName);
        OctreeFileFormat.OctreeData data;
        Consumer<String> stepConsumer = step -> task.update("(1/4) Loading octree (" + step + ")");

        try (DataInputStream in = new DataInputStream(new FastBufferedInputStream(new GZIPInputStream(new PositionalInputStream(ioContext.getSceneFileInputStream(fileName), pos -> {
          task.updateInterval((int) (pos * progressScale), 1);
        }))))) {
          data = OctreeFileFormat.load(in, octreeImplementation, this.biomeStructureImplementation, stepConsumer);
        } catch (PackedOctree.OctreeTooBigException e) {
          // Octree too big, reload file and force loading as NodeBasedOctree
          Log.warn("Octree was too big when loading dump, reloading with old (slower and bigger) implementation.");
          DataInputStream inRetry = new DataInputStream(new FastBufferedInputStream(new GZIPInputStream(new PositionalInputStream(ioContext.getSceneFileInputStream(fileName), pos -> {
            task.updateInterval((int) (pos * progressScale), 1);
          }))));
          data = OctreeFileFormat.load(inRetry, "NODE", this.biomeStructureImplementation, stepConsumer);
        }

        worldOctree = data.worldTree;
        worldOctree.setTimestamp(fileTimestamp);
        grassTexture = data.grassColors;
        foliageTexture = data.foliageColors;
        dryFoliageTexture = data.dryFoliageColors;
        waterTexture = data.waterColors;
        if (waterTexture == null) {
          // this dump is so old that it doesn't contain a water texture (Chunky 2.3.0, #691)
          waterTexture = BiomeStructure.get(this.biomeStructureImplementation).create();
        }
        palette = data.palette;
        palette.applyMaterials();
        Log.info("Octree loaded");
        calculateOctreeOrigin(chunksToLoadByRegion, data.version < 6);
        camera.setWorldSize(1 << worldOctree.getDepth());

        try (TaskTracker.Task bvhTask = taskTracker.task("(2/4) Building world BVH")) {
          buildBvh(bvhTask);
        }
        try (TaskTracker.Task bvhTask = taskTracker.task("(3/4) Building actor BVH")) {
          buildActorBvh(bvhTask);
        }
        try (TaskTracker.Task bvhTask = taskTracker.task("(4/4) Building fog BVH")) {
          buildFogVolumeBVH(bvhTask);
        }

        return true;
      } catch (IOException e) {
        Log.error("Failed to load chunk data!", e);
        return false;
      }
    }
  }

  public synchronized boolean loadDump(SceneIOProvider ioContext, TaskTracker taskTracker) {
    if (!tryLoadDump(ioContext, name + ".dump", taskTracker)) {
      // Failed to load the default render dump - try the backup file.
      if (!tryLoadDump(ioContext, name + ".dump.backup", taskTracker)) {
        // we don't have the old render state, so reset spp and render time
        spp = 0;
        renderTime = 0;
        lastPassTime = 0;
        return false;
      }
    }
    return true;
  }

  /**
   * @return {@code true} if the render dump was successfully loaded
   */
  private boolean tryLoadDump(SceneIOProvider ioContext, String fileName, TaskTracker taskTracker) {
    File dumpFile = ioContext.getSceneFile(fileName);
    if (!dumpFile.isFile()) {
      if (spp != 0) {
        // The scene state says the render had some progress, so we should warn
        // that the render dump does not exist.
        Log.warn("Render dump not found: " + fileName);
      }
      return false;
    }

    Log.info("Loading render dump: " + dumpFile);
    try (FileInputStream inputStream = new FileInputStream(dumpFile)) {
      RenderDump.load(inputStream, this, taskTracker);
    } catch (IOException | IllegalStateException e) {
      // The render dump was possibly corrupt.
      Log.warn("Failed to load the render dump", e);
      return false;
    }
    postProcessFrame(taskTracker);

    Log.info("Render dump loaded: " + fileName);
    return true;
  }

  /**
   * Copies a pixel in-buffer.
   */
  @Deprecated(forRemoval = true)
  public void copyPixel(int jobId, int offset) {
    System.arraycopy(samples, jobId * 3, samples, (jobId + offset) * 3, 3);
  }

  /**
   * @return scene status text.
   */
  public synchronized String sceneStatus() {
    try {
      if (!haveLoadedChunks()) {
        return "No chunks loaded!";
      } else {
        StringBuilder buf = new StringBuilder();
        Ray ray = new Ray();
        IntersectionRecord intersectionRecord = new IntersectionRecord();
        if (traceTarget(ray, intersectionRecord) && intersectionRecord.material instanceof Block) {
          Block block = (Block) intersectionRecord.material;
          buf.append(String.format("Target distance: %.2f m\n", intersectionRecord.distance));
          buf.append(String.format("Target material: %s\n", block.name));
          String description = block.description();
          if (!description.isEmpty()) {
            buf.append(" (").append(description).append(")");
          }
          buf.append("\n");
        }
        Vector3 pos = camera.getPosition();
        buf.append(String.format("Camera position: (%.1f, %.1f, %.1f)\n", pos.x, pos.y, pos.z));
        ray.o.set(pos.rSub(origin));
        buf.append(String.format("Ray material: %s\n", getWorldMaterial(ray).name));

        buf.append("Camera facing: ");
        double yaw = camera.getYaw();
        yaw = (yaw + Math.PI*2) % (Math.PI*2);
        int index = (int)Math.floor((yaw + Math.PI/8) / (Math.PI/4)) % 8;
        buf.append(new String[]{"west", "southwest", "south", "southeast", "east", "northeast", "north", "northwest"}[index]);
        index = (int)Math.floor((yaw + Math.PI/4) / (Math.PI/2)) % 4;
        buf.append(" (towards ");
        buf.append(new String[]{"negative X", "positive Z", "positive X", "negative Z"}[index]);
        buf.append(")");

        return buf.toString();
      }

    } catch (IllegalStateException e) {
      Log.error("Unexpected exception while rendering back buffer", e);
    }
    return "";
  }

  /**
   * Prepare the front buffer for rendering by flipping the back and front buffer.
   */
  public synchronized void swapBuffers() {
    finalized = false;
    BitmapImage tmp = frontBuffer;
    frontBuffer = backBuffer;
    backBuffer = tmp;
  }

  /**
   * Call the consumer with the current front frame buffer.
   */
  public synchronized void withBufferedImage(Consumer<BitmapImage> consumer) {
    if (frontBuffer != null) {
      consumer.accept(frontBuffer);
    }
  }

  /**
   * Get direct access to the sample buffer.
   *
   * @return The sample buffer for this scene
   */
  public double[] getSampleBuffer() {
    return samples;
  }

  /**
   * Get the back buffer of the current frame (in ARGB format).
   *
   * @return Back buffer
   */
  public BitmapImage getBackBuffer() {
    return backBuffer;
  }

  /**
   * @return returns a view of the alpha channel as uint8 array
   * @deprecated Replaced by {@link #getAlphaBuffer()}
   */
  @Deprecated(forRemoval = true)
  public byte[] getAlphaChannel() {
    if(alphaBuffer.getType() != AlphaBuffer.Type.UINT8) {
      throw new UnsupportedOperationException(
        "Export Format uses out-of-date API, please update the plugin for \""+ pictureExportFormat.getName() +"\""
      );
    }
    return alphaBuffer.getBuffer().array();
  }

  public AlphaBuffer getAlphaBuffer() {
    return alphaBuffer;
  }

  /**
   * @return <code>true</code> if the rendered buffer should be finalized
   */
  public boolean shouldFinalizeBuffer() {
    return finalizeBuffer;
  }

  /**
   * Set the buffer update flag. The buffer update flag decides whether the
   * renderer should update the buffered image.
   */
  public void setBufferFinalization(boolean value) {
    finalizeBuffer = value;
  }

  /**
   * @param x X coordinate in octree space
   * @param z Z coordinate in octree space
   * @return Foliage color for the given coordinates
   */
  public float[] getFoliageColor(int x, int y, int z) {
    if (biomeColors) {
      float[] color = foliageTexture.get(x, y, z);
      if (color != null) {
        return color;
      }
    }
    return Biomes.biomesPrePalette[0].foliageColorLinear;
  }

  /**
   * @param x X coordinate in octree space
   * @param z Z coordinate in octree space
   * @return Foliage color for the given coordinates
   */
  public float[] getDryFoliageColor(int x, int y, int z) {
    if (biomeColors && dryFoliageTexture != null) { // older scenes don't have a dry foliage color
      float[] color = dryFoliageTexture.get(x, y, z);
      if (color != null) {
        return color;
      }
    }
    return Biomes.biomesPrePalette[0].dryFoliageColorLinear;
  }

  /**
   * @param x X coordinate in octree space
   * @param z Z coordinate in octree space
   * @return Grass color for the given coordinates
   */
  public float[] getGrassColor(int x, int y, int z) {
    if (biomeColors) {
      float[] color = grassTexture.get(x, y, z);
      if (color != null) {
        return color;
      }
    }
    return Biomes.biomesPrePalette[0].grassColorLinear;
  }

  /**
   * @param x X coordinate in octree space
   * @param z Z coordinate in octree space
   * @return Water color for the given coordinates
   */
  public float[] getWaterColor(int x, int y, int z) {
    if (biomeColors && waterTexture != null) {
      float[] color = waterTexture.get(x, y, z);

      if (color != null) {
        if (color[0] > 0 || color[1] > 0 || color[2] > 0) {
          return color;
        }
      }
    }
    return Biomes.biomesPrePalette[0].waterColorLinear;
  }

  /**
   * Query if a position is loaded.
   */
  public boolean isChunkLoaded(int x, int y, int z) {
    return waterTexture != null && waterTexture.get(x, y, z) != null;
  }

  /**
   * Merge a render dump into this scene.
   */
  public void mergeDump(File dumpFile, TaskTracker taskTracker) {
    Log.info("Merging render dump: " + dumpFile);
    try(FileInputStream inputStream = new FileInputStream(dumpFile)) {
      RenderDump.merge(inputStream, this, taskTracker);
      postProcessFrame(taskTracker);
      Log.info("Render dump merged: " + dumpFile);
    } catch (IOException e) {
      Log.warn("Failed to merge the render dump", e);
    }
  }

  public void setSaveSnapshots(boolean value) {
    saveSnapshots = value;
  }

  public boolean shouldSaveSnapshots() {
    return saveSnapshots;
  }

  public Material getWorldMaterial(Ray ray) {
    int x = (int) QuickMath.floor(ray.o.x);
    int y = (int) QuickMath.floor(ray.o.y);
    int z = (int) QuickMath.floor(ray.o.z);
    Block material = worldOctree.getBlock(x, y, z, palette);
    if (!material.hidden) {
      if (material == Air.INSTANCE || material == Void.INSTANCE) {
        if (isUnderWaterPlane(ray.o)) {
          return WaterPlaneMaterial.INSTANCE;
        } else {
          return material;
        }
      } else if (material.isInside(ray)) {
        return material;
      } else if (material.isWaterlogged()) {
        if (worldOctree.getBlock(x, y + 1, z, palette).isWaterFilled()) {
          return palette.water;
        } else if (ray.o.y - QuickMath.floor(ray.o.y) < 1 - WaterModel.TOP_BLOCK_GAP) {
          return palette.water;
        }
      }
    }
    if (isUnderWaterPlane(ray.o)) {
      return WaterPlaneMaterial.INSTANCE;
    } else {
      return Air.INSTANCE;
    }
  }

  public boolean isInWater(Ray ray) {
    if (isWaterPlaneEnabled() && ray.o.y + origin.y < getEffectiveWaterPlaneHeight()) {
      if (getWaterPlaneChunkClip()) {
        if (!isChunkLoaded((int)Math.floor(ray.o.x), (int)Math.floor(ray.o.y), (int)Math.floor(ray.o.z))) {
          return true;
        }
      } else {
        return true;
      }
    }
    if (worldOctree.isInside(ray.o)) {
      int x = (int) QuickMath.floor(ray.o.x);
      int y = (int) QuickMath.floor(ray.o.y);
      int z = (int) QuickMath.floor(ray.o.z);
      Block block = worldOctree.getBlock(x, y, z, palette);
      return block.isWater()
          && block.isInside(ray);
    }
    return false;
  }

  public boolean isInsideOctree(Vector3 point) {
    return worldOctree.isInside(point);
  }

  public void setFogColor(Vector3 color) {
    fog.getFogColor().set(color);
    refresh();
  }

  @Override public synchronized JsonObject toJson() {
    JsonObject json = new JsonObject();
    json.add("sdfVersion", SDF_VERSION);
    json.add("name", name);
    json.add("canvasConfig", canvasConfig.toJson());
    json.add("yClipMin", yClipMin);
    json.add("yClipMax", yClipMax);
    json.add("yMin", yMin);
    json.add("yMax", yMax);
    json.add("exposure", exposure);
    JsonArray postprocessingFilters = new JsonArray();
    for (PostProcessingFilter filter : this.postprocessingFilters) {
      postprocessingFilters.add(filter.toJson());
    }
    json.add("postprocessingFilters", postprocessingFilters);
    json.add("outputMode", pictureExportFormat.getName());
    json.add("renderTime", renderTime);
    json.add("spp", spp);
    json.add("sppTarget", sppTarget);
    json.add("branchCount", branchCount);
    json.add("rayDepth", rayDepth);
    json.add("pathTrace", mode != RenderMode.PREVIEW);
    json.add("dumpFrequency", dumpFrequency);
    json.add("saveSnapshots", saveSnapshots);
    json.add("emitterIntensity", emitterIntensity);
    json.add("emitterMappingExponent", emitterMappingExponent);
    json.add("emitterMappingType", emitterMappingType.getId());
    json.add("sunSamplingStrategy", sunSamplingStrategy.getId());
    json.add("waterShadingStrategy", waterShadingStrategy.getId());
    json.add("currentWaterShader", currentWaterShader.toJson());
    json.add("fog", fog.toJson());
    json.add("fogVolumeStore", fogVolumeStore.toJson());
    JsonArray cloudLayersArray = new JsonArray();
    for (CloudLayer cloudLayer : cloudLayers) {
      cloudLayersArray.add(cloudLayer.toJson());
    }
    json.add("cloudLayers", cloudLayersArray);
    json.add("biomeColorsEnabled", biomeColors);
    json.add("biomeBlendingRadius", biomeBlendingRadius);
    json.add("transparentSky", transparentSky);
    json.add("waterWorldEnabled", waterPlaneEnabled);
    json.add("waterWorldHeight", waterPlaneHeight);
    json.add("waterWorldHeightOffsetEnabled", waterPlaneOffsetEnabled);
    json.add("waterWorldClipEnabled", waterPlaneChunkClip);
    json.add("hideUnknownBlocks", hideUnknownBlocks);

    if (!worldPath.isEmpty()) {
      // Save world info.
      JsonObject world = new JsonObject();
      world.add("path", worldPath);
      world.add("dimension", worldDimension.getNamespacedName());
      json.add("world", world);
    }

    json.add("camera", camera.toJson());
    json.add("sun", sun.toJson());
    json.add("sky", sky.toJson());
    JsonObject cameraPresets = this.cameraPresets.copy();
    for (JsonMember item : cameraPresets.members) {
      item.value.object().remove("name");
    }
    json.add("cameraPresets", cameraPresets);
    JsonArray chunkList = new JsonArray();
    for (ChunkPosition pos : chunks) {
      JsonArray chunk = new JsonArray();
      chunk.add(pos.x);
      chunk.add(pos.z);
      chunkList.add(chunk);
    }

    // Save material settings.
    json.add("materials", mapToJson(materials));
    json.add("paletteMaterials", savePalette());

    // TODO: add regionList to compress the scene description size.
    json.add("chunkList", chunkList);

    json.add("octreeImplementation", octreeImplementation);
    json.add("emitterSamplingStrategy", emitterSamplingStrategy.name());
    json.add("preventNormalEmitterWithSampling", preventNormalEmitterWithSampling);

    json.add("animationTime", animationTime);

    json.add("renderer", renderer);
    json.add("previewRenderer", previewRenderer);

    entities.writeJsonData(json);
    json.add("additionalData", additionalData);

    return json;
  }

  private JsonObject mapToJson(Map<String, JsonValue> map) {
    JsonObject object = new JsonObject(map.size());
    map.forEach(object::add);
    return object;
  }

  private JsonObject savePalette() {
    JsonObject object = new JsonObject(paletteMaterials.size());
    paletteMaterials.forEach((blockSpec, properties) -> {
      int id = palette.indexOf(blockSpec);
      if (id != -1) {
        object.add(String.valueOf(id), properties);
      }
    });
    return object;
  }

  /**
   * Reset the scene settings and import from a JSON object.
   */
  @Override
  public synchronized void fromJson(JsonObject json) {
    boolean finalizeBufferPrev = finalizeBuffer;  // Remember the finalize setting.
    Scene scene = new Scene();
    scene.importFromJson(json);
    copyState(scene);
    copyTransients(scene);
    finalizeBuffer = finalizeBufferPrev; // Restore the finalize setting.

    setResetReason(ResetReason.SCENE_LOADED);
    sdfVersion = json.get("sdfVersion").intValue(-1);
    name = json.get("name").stringValue("default");
  }

  @Override
  public void reset() {

  }

  public EntityLoadingPreferences getEntityLoadingPreferences() {
    return entities.getEntityLoadingPreferences();
  }

  public Collection<Entity> getEntities() {
    return entities.getEntities();
  }

  public Collection<Entity> getActors() {
    return entities.getActors();
  }

  public MinecraftProfile getPlayerProfile(PlayerEntity player) {
    return entities.getAssociatedProfile(player);
  }

  public void addActor(Entity entity) {
    entities.addActor(entity);
    rebuildActorBvh();
  }

  public void removeEntity(Entity entity) {
    entities.removeEntity(entity);
    rebuildBvh();
  }

  public void addPlayer(PlayerEntity player) {
    entities.addPlayer(player);
    rebuildActorBvh();
  }

  public void clearEntities() {
    entities.clear();
    rebuildBvh();
  }

  public List<CloudLayer> getCloudLayers() {
    return this.cloudLayers;
  }

  public void addCloudLayer() {
    this.cloudLayers.add(new CloudLayer());
    refresh();
  }

  public void removeCloudLayer(int index) {
    this.cloudLayers.remove(index);
    refresh();
  }

  public List<FogVolume> getFogVolumes() {
    return this.fogVolumeStore.listFogVolumes();
  }

  public void addFogVolume(FogVolumeShape shape) {
    if (fogVolumeStore.addVolume(shape)) {
      buildFogVolumeBVH();
    } else {
      refresh();
    }
  }

  public void removeFogVolume(int index) {
    if (fogVolumeStore.removeVolume(index)) {
      buildFogVolumeBVH();
    } else {
      refresh();
    }
  }

  public void buildFogVolumeBVH() {
    buildFogVolumeBVH(TaskTracker.Task.NONE);
  }

  public void buildFogVolumeBVH(TaskTracker.Task task) {
    fogVolumeStore.finalizeLoading();
    fogVolumeStore.buildBvh(task, origin);
    refresh();
  }

  /**
   * Clears the scene, preparing to load fresh chunks.
   */
  public void clear() {
    cameraPresets = new JsonObject();
    entities.clear();
    fogVolumeStore.clear();
    materials.clear();
    paletteMaterials.clear();
  }

  /** Create a backup of a scene file. */
  public void backupFile(File sceneDirectory, File file) {
    if (file.exists()) {
      // Try to create backup. It is not a problem if we fail this.
      String backupFileName = file.getName() + ".backup";
      File backup = new File(sceneDirectory, backupFileName);
      if (backup.exists()) {
        //noinspection ResultOfMethodCallIgnored
        backup.delete();
      }
      if (!file.renameTo(new File(sceneDirectory, backupFileName))) {
        Log.info("Could not create backup " + backupFileName);
      }
    }
  }

  public boolean getForceReset() {
    return forceReset;
  }

  public synchronized void setRenderMode(RenderMode renderMode) {
    this.mode = renderMode;
  }

  public synchronized void forceReset() {
    setResetReason(ResetReason.MODE_CHANGE);
    forceReset = true;

    // Wake up waiting threads.
    notifyAll();
  }

  /**
   * Resets the scene state to the default state.
   *
   * @param name sets the name for the scene
   */
  public synchronized void resetScene(String name, SceneFactory sceneFactory) {
    boolean finalizeBufferPrev = finalizeBuffer;  // Remember the finalize setting.
    Scene newScene = sceneFactory.newScene();
    newScene.initBuffers();
    if (name != null) {
      newScene.setName(name);
    }
    copyState(newScene, false);
    copyTransients(newScene);
    moveCameraToCenter();
    ExtraMaterials.loadDefaultMaterialProperties();
    forceReset = true;
    resetReason = ResetReason.SETTINGS_CHANGED;
    mode = RenderMode.PREVIEW;
    finalizeBuffer = finalizeBufferPrev;
  }

  /**
   * Parse the scene description from a JSON file.
   *
   * <p>This initializes the sample buffers.
   *
   * @param in Input stream to read the JSON data from. The stream will
   * be closed when done.
   */
  public void loadDescription(InputStream in) throws IOException {
    try (JsonParser parser = new JsonParser(in)) {
      JsonObject json = parser.parse().object();
      fromJson(json);
    } catch (JsonParser.SyntaxError e) {
      throw new IOException("JSON syntax error");
    }
  }

  /**
   * Write the scene description as JSON.
   *
   * @param out Output stream to write the JSON data to.
   * The stream will not be closed when done.
   */
  public void saveDescription(OutputStream out) throws IOException {
    PrettyPrinter pp = new PrettyPrinter("  ", new PrintStream(out));
    JsonObject json = toJson();
    json.prettyPrint(pp);
  }

  /**
   * Replace the current settings from exported JSON settings.
   *
   * <p>This (re)initializes the sample buffers for the scene.
   */
  public synchronized void importFromJson(JsonObject json) {
    // The scene is refreshed so that any ongoing renders will restart.
    // We do this in case some setting that requires restart changes.
    // TODO: check if we actually need to reset the scene based on changed settings.
    refresh();

    int oldWidth = canvasConfig.getWidth();
    int oldHeight = canvasConfig.getHeight();
    canvasConfig.fromJson(json.get("canvasConfig").asObject());
    if(oldWidth != canvasConfig.getWidth() || oldHeight != canvasConfig.getHeight() || samples == null) {
      initBuffers();
    }

    yClipMin = json.get("yClipMin").asInt(yClipMin);
    yClipMax = json.get("yClipMax").asInt(yClipMax);
    yMin = json.get("yMin").asInt(Math.max(yClipMin, yMin));
    yMax = json.get("yMax").asInt(Math.min(yClipMax, yMax));

    exposure = json.get("exposure").doubleValue(exposure);
    JsonArray postprocessingFilters = json.get("postprocessingFilters").array();
    this.postprocessingFilters.clear();
    for (JsonValue filter : postprocessingFilters) {
      JsonObject filterJson = filter.object();
      PostProcessingFilter postprocessingFilter;
      try {
        postprocessingFilter =
            PostProcessingFilters.getPostProcessingFilterFromId(filterJson.get("id").
                    stringValue(DEFAULT_POSTPROCESSING_FILTER_ID)).
                orElseGet(() -> {
                  String filterId = filterJson.get("id").stringValue(null);
                  if (filterId != null) {
                    Log.warn("The post processing filter " + filterId
                        + " is unknown. Maybe you're missing a plugin that was used to "
                        + "create this scene?");
                  }
                  return PostProcessingFilters.getPostProcessingFilterFromId(DEFAULT_POSTPROCESSING_FILTER_ID).get();
                }).newInstance();
      } catch (InstantiationException | IllegalAccessException ex) {
        throw new RuntimeException(ex);
      }
      postprocessingFilter.fromJson(filterJson);
      this.postprocessingFilters.add(postprocessingFilter);
    }
    pictureExportFormat = PictureExportFormats
      .getFormat(json.get("outputMode").stringValue(pictureExportFormat.getName()))
      .orElse(PictureExportFormats.PNG);
    sppTarget = json.get("sppTarget").intValue(sppTarget);
    branchCount = json.get("branchCount").intValue(branchCount);
    rayDepth = json.get("rayDepth").intValue(rayDepth);
    if (!json.get("pathTrace").isUnknown()) {
      boolean pathTrace = json.get("pathTrace").boolValue(false);
      if (pathTrace) {
        mode = RenderMode.PAUSED;
      } else {
        mode = RenderMode.PREVIEW;
      }
    }
    dumpFrequency = json.get("dumpFrequency").intValue(dumpFrequency);
    saveSnapshots = json.get("saveSnapshots").boolValue(saveSnapshots);
    emitterIntensity = json.get("emitterIntensity").doubleValue(emitterIntensity);
    emitterMappingExponent = json.get("emitterMappingExponent").doubleValue(emitterMappingExponent);
    emitterMappingType = EmitterMappingType.valueOf(json.get("emitterMappingType").asString(DEFAULT_EMITTER_MAPPING_TYPE.getId()));

    sunSamplingStrategy = SunSamplingStrategy.get(json.get("sunSamplingStrategy").asString(sunSamplingStrategy.getId()));

    waterShadingStrategy = WaterShadingStrategy.valueOf(json.get("waterShadingStrategy").asString(waterShadingStrategy.getId()));
    setCurrentWaterShader(waterShadingStrategy);
    currentWaterShader.fromJson(json.get("currentWaterShader").asObject());

    biomeColors = json.get("biomeColorsEnabled").boolValue(biomeColors);
    biomeBlendingRadius = json.get("biomeBlendingRadius").intValue(biomeBlendingRadius);
    transparentSky = json.get("transparentSky").boolValue(transparentSky);
    JsonValue fogObj = json.get("fog");
    if (fogObj.isObject()) {
      fog.importFromJson(fogObj.asObject(), this);
    } else {
      fog.importFromLegacy(json);
    }

    if(!json.get("waterHeight").isUnknown()) {
      // fallback for older scene versions were waterPlane was enabled by using height = 0
      waterPlaneHeight = json.get("waterHeight").doubleValue(waterPlaneHeight);
      waterPlaneEnabled = waterPlaneHeight > 0;
      waterPlaneOffsetEnabled = true;
    } else {
      waterPlaneEnabled = json.get("waterWorldEnabled").boolValue(waterPlaneEnabled);
      waterPlaneHeight = json.get("waterWorldHeight").doubleValue(waterPlaneHeight);
      waterPlaneOffsetEnabled = json.get("waterWorldHeightOffsetEnabled")
        .boolValue(waterPlaneOffsetEnabled);
      waterPlaneChunkClip = json.get("waterWorldClipEnabled").boolValue(waterPlaneChunkClip);
    }

    hideUnknownBlocks = json.get("hideUnknownBlocks").boolValue(hideUnknownBlocks);
    materials = json.get("materials").object().copy().toMap();
    tempMaterialMap.clear();
    if (json.get("paletteMaterials").isObject()) {
      JsonObject paletteMaterials = json.get("paletteMaterials").object();
      for (JsonMember member : paletteMaterials) {
        this.tempMaterialMap.put(Integer.parseInt(member.getName()), member.getValue());
      }
    }
    importMaterials();

    // Load world info.
    if (json.get("world").isObject()) {
      JsonObject world = json.get("world").object();
      worldPath = world.get("path").stringValue(worldPath);

      if (world.get("dimension") instanceof JsonString) {
        // dimension already is a string (or undefined)
        worldDimension = Dimension.Identifier.fromNamespacedName(world.get("dimension").stringValue("minecraft:overworld"));
      } else {
        // backward compatibility with old scene files
        worldDimension = Dimension.Identifier.fromLegacyId(world.get("dimension").intValue(0));
      }
    }

    if (json.get("camera").isObject()) {
      camera.importFromJson(json.get("camera").object());
    }

    if (json.get("sun").isObject()) {
      sun.importFromJson(json.get("sun").object());
    }

    if (json.get("sky").isObject()) {
      sky.importFromJson(json.get("sky").object());
    }

    if (json.get("cameraPresets").isObject()) {
      JsonObject cameraPresets = json.get("cameraPresets").object();
      for (JsonMember member : cameraPresets.members) {
        member.value.object().set("name", new JsonString(member.name));
      }
      this.cameraPresets = cameraPresets;
    }

    fogVolumeStore.fromJson(json.get("fogVolumeStore").asObject());

    cloudLayers.clear();
    if (json.get("cloudLayers").isArray()) {
      JsonArray cloudLayersArray = json.get("cloudLayers").array();
      for (JsonValue element : cloudLayersArray) {
        CloudLayer cloudLayer = new CloudLayer();
        cloudLayer.fromJson(element.asObject());
        cloudLayers.add(cloudLayer);
      }
    }

    // Current SPP and render time are read after loading
    // other settings which can reset the render status.
    spp = json.get("spp").intValue(spp);
    renderTime = json.get("renderTime").longValue(renderTime);
    lastPassTime = 0;

    if (json.get("chunkList").isArray()) {
      JsonArray chunkList = json.get("chunkList").array();
      chunks.clear();
      for (JsonValue elem : chunkList) {
        JsonArray chunk = elem.array();
        int x = chunk.get(0).intValue(Integer.MAX_VALUE);
        int z = chunk.get(1).intValue(Integer.MAX_VALUE);
        if (x != Integer.MAX_VALUE && z != Integer.MAX_VALUE) {
          chunks.add(new ChunkPosition(x, z));
        }
      }
    }

    octreeImplementation = json.get("octreeImplementation").asString(PersistentSettings.getOctreeImplementation());

    emitterSamplingStrategy = EmitterSamplingStrategy.valueOf(json.get("emitterSamplingStrategy").asString(emitterSamplingStrategy.getId()));
    preventNormalEmitterWithSampling = json.get("preventNormalEmitterWithSampling").asBoolean(PersistentSettings.getPreventNormalEmitterWithSampling());

    animationTime = json.get("animationTime").doubleValue(animationTime);

    renderer = json.get("renderer").asString(renderer);
    previewRenderer = json.get("previewRenderer").asString(previewRenderer);

    entities.importJsonData(json);

    additionalData = json.get("additionalData").object();
  }

  /**
   * Called when the scene description has been altered in a way that
   * forces the rendering to restart.
   */
  public synchronized void refresh() {
    refresh(ResetReason.SETTINGS_CHANGED);
  }

  /**
   * Called when the scene description has been altered in a way that
   * should be saved to disk.
   */
  public synchronized void softRefresh() {
    refresh(ResetReason.SETTINGS_CHANGED_SOFT);
  }

  private synchronized void refresh(ResetReason reason) {
    if (mode == RenderMode.PAUSED) {
      mode = RenderMode.RENDERING;
    }
    if (reason.shouldRerender()) {
      spp = 0;
      renderTime = 0;
      lastPassTime = 0;
    }
    setResetReason(reason);
    notifyAll();
  }

  /**
   * @return The sun state object.
   */
  public Sun sun() {
    return sun;
  }

  /**
   * @return The sky state object.
   */
  public Sky sky() {
    return sky;
  }

  /**
   * @return The camera state object.
   */
  public Camera camera() {
    return camera;
  }

  public void saveCameraPreset(String name) {
    camera.name = name;
    cameraPresets.set(name, camera.toJson());
  }

  public void loadCameraPreset(String name) {
    JsonValue value = cameraPresets.get(name);
    if (value.isObject()) {
      camera.importFromJson(value.object());
      refresh();
    }
  }

  public void deleteCameraPreset(String name) {
    for (int i = 0; i < cameraPresets.size(); ++i) {
      if (cameraPresets.get(i).name.equals(name)) {
        cameraPresets.remove(i);
        return;
      }
    }
  }

  public JsonObject getCameraPresets() {
    return cameraPresets;
  }

  public RenderMode getMode() {
    return mode;
  }

  public void setFogDensity(double newValue) {
    if (newValue != fog.getUniformDensity()) {
      fog.setUniformDensity(newValue);
      refresh();
    }
  }

  public void setSkyFogDensity(double newValue) {
    if (newValue != fog.getSkyFogDensity()) {
      fog.setSkyFogDensity(newValue);
      refresh();
    }
  }

  public void setFastFog(boolean value) {
    if (fog.isFastFog() != value) {
      fog.setFastFog(value);
      refresh();
    }
  }

  public void setFogMode(FogMode mode) {
    if (fog.getFogMode() != mode) {
      fog.setFogMode(mode);
      refresh();
    }
  }

  public PictureExportFormat getPictureExportFormat() {
    return pictureExportFormat;
  }

  public void setPictureExportFormat(PictureExportFormat mode) {
    pictureExportFormat = mode;
  }

  public int numberOfChunks() {
    return chunks.size();
  }

  public Collection<ChunkPosition> getChunks() {
    return Collections.unmodifiableCollection(chunks);
  }

  /**
   * Get the reset reason.
   * @return the current reset reason
   */
  public ResetReason getResetReason() {
    return resetReason;
  }

  public void setResetReason(ResetReason resetReason) {
    this.resetReason = resetReason;
  }

  private void importPaletteMaterials() {
    palette.blockSpecs().forEach(blockSpec -> {
      JsonValue properties = paletteMaterials.get(blockSpec);
      if (properties != null) {
        palette.updateProperties(blockSpec, block -> {
          block.loadMaterialProperties(properties.asObject());
        });
      }
    });
  }

  public void importMaterials() {
    ExtraMaterials.loadDefaultMaterialProperties();
    MaterialStore.collections.forEach((name, coll) -> importMaterial(materials, name, coll));
    importPaletteMaterials();
    ExtraMaterials.idMap.forEach((name, material) -> {
      JsonValue properties = materials.get(name);
      if (properties != null) {
        material.loadMaterialProperties(properties.asObject());
      }});
  }

  private void importMaterial(Map<String, JsonValue> propertyMap, String name,
      Collection<? extends Material> materials) {
    JsonValue value = propertyMap.get(name);
    if (value != null) {
      JsonObject properties = value.object();
      for (Material material : materials) {
        material.loadMaterialProperties(properties);
      }
    }
  }

  /**
   * Modifies the emittance property for the given material.
   */
  public void setEmittance(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("emittance", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setEmittance(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("emittance", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the emittance color property for the given material.
   */
  public void setEmittanceColor(String materialName, Vector3 value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("emittanceColor", ColorUtil.rgbToJson(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setEmittanceColor(BlockSpec blockSpec, Vector3 value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("emittanceColor", ColorUtil.rgbToJson(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the emittance property for the given material.
   */
  public void setEmitterMappingOffset(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("emitterMappingOffset", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setEmitterMappingOffset(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("emitterMappingOffset", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the useReferenceColors property for the given material.
   */
  public void setUseReferenceColors(String materialName, boolean value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("useReferenceColors", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setUseReferenceColors(BlockSpec blockSpec, boolean value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("useReferenceColors", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the emittance property for the given material.
   */
  public void setEmitterMappingTypeOverride(String materialName, EmitterMappingType value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("emitterMappingType", Json.of(value.getId()));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setEmitterMappingTypeOverride(BlockSpec blockSpec, EmitterMappingType value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("emitterMappingType", Json.of(value.getId()));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setEmitterMappingReferenceColors(String materialName, List<Vector4> values) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    JsonArray referenceColors = new JsonArray(values.size());
    values.forEach(value -> {
      JsonObject referenceColorObject = new JsonObject();
      referenceColorObject.add("red", value.x);
      referenceColorObject.add("green", value.y);
      referenceColorObject.add("blue", value.z);
      referenceColorObject.add("range", value.w);
      referenceColors.add(referenceColorObject);
    });
    material.set("emitterMappingReferenceColors", referenceColors);
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setEmitterMappingReferenceColors(BlockSpec blockSpec, List<Vector4> values) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    JsonArray referenceColors = new JsonArray(values.size());
    values.forEach(value -> {
      JsonObject referenceColorObject = new JsonObject();
      referenceColorObject.add("red", value.x);
      referenceColorObject.add("green", value.y);
      referenceColorObject.add("blue", value.z);
      referenceColorObject.add("range", value.w);
      referenceColors.add(referenceColorObject);
    });
    material.set("emitterMappingReferenceColors", referenceColors);
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the alpha property for the given material.
   */
  public void setAlpha(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("alpha", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setAlpha(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("alpha", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the subsurface scattering probability property for the given material.
   */
  public void setSubsurfaceScattering(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("subsurfaceScattering", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setSubsurfaceScattering(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("subsurfaceScattering", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the diffuse color property for the given material.
   */
  public void setDiffuseColor(String materialName, Vector3 value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("diffuseColor", ColorUtil.rgbToJson(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setDiffuseColor(BlockSpec blockSpec, Vector3 value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("diffuseColor", ColorUtil.rgbToJson(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the specular coefficient property for the given material.
   */
  public void setSpecular(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("specular", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setSpecular(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("specular", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the index of refraction property for the given material.
   */
  public void setIor(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("ior", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setIor(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("ior", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the roughness property for the given material.
   */
  public void setPerceptualSmoothness(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("roughness", Json.of(Math.pow(1 - value, 2)));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setPerceptualSmoothness(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("roughness", Json.of(Math.pow(1 - value, 2)));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the transmission roughness property for the given material.
   */
  public void setPerceptualTransmissionSmoothness(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("transmissionRoughness", Json.of(Math.pow(1 - value, 2)));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setPerceptualTransmissionSmoothness(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("transmissionRoughness", Json.of(Math.pow(1 - value, 2)));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the metalness property for the given material.
   */
  public void setMetalness(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("metalness", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setMetalness(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("metalness", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the transmission metalness property for the given material.
   */
  public void setTransmissionMetalness(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("transmissionMetalness", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setTransmissionMetalness(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("transmissionMetalness", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the specular color property for the given material.
   */
  public void setSpecularColor(String materialName, Vector3 value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("specularColor", ColorUtil.rgbToJson(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setSpecularColor(BlockSpec blockSpec, Vector3 value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("specularColor", ColorUtil.rgbToJson(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the transmission specular color property for the given material.
   */
  public void setTransmissionSpecularColor(String materialName, Vector3 value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("transmissionSpecularColor", ColorUtil.rgbToJson(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setTransmissionSpecularColor(BlockSpec blockSpec, Vector3 value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("transmissionSpecularColor", ColorUtil.rgbToJson(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the volume density property for the given material.
   */
  public void setVolumeDensity(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("volumeDensity", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setVolumeDensity(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("volumeDensity", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the volume anisotropy property for the given material.
   */
  public void setVolumeAnisotropy(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("volumeAnisotropy", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setVolumeAnisotropy(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("volumeAnisotropy", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the volume anisotropy property for the given material.
   */
  public void setVolumeEmittance(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("volumeEmittance", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setVolumeEmittance(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("volumeEmittance", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the volume color property for the given material.
   */
  public void setVolumeEmittanceColor(String materialName, Vector3 value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("volumeEmittanceColor", ColorUtil.rgbToJson(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setVolumeEmittanceColor(BlockSpec blockSpec, Vector3 value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("volumeEmittanceColor", ColorUtil.rgbToJson(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the volume color property for the given material.
   */
  public void setVolumeColor(String materialName, Vector3 value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("volumeColor", ColorUtil.rgbToJson(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setVolumeColor(BlockSpec blockSpec, Vector3 value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("volumeColor", ColorUtil.rgbToJson(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the absorption property for the given material.
   */
  public void setAbsorption(String materialName, float value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("absorption", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setAbsorption(BlockSpec blockSpec, float value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("absorption", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the absorption color property for the given material.
   */
  public void setAbsorptionColor(String materialName, Vector3 value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("absorptionColor", ColorUtil.rgbToJson(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setAbsorptionColor(BlockSpec blockSpec, Vector3 value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("absorptionColor", ColorUtil.rgbToJson(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the opaque property for the given material.
   */
  public void setOpaque(String materialName, boolean value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("opaque", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setOpaque(BlockSpec blockSpec, boolean value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("opaque", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  /**
   * Modifies the hidden property for the given material.
   */
  public void setHidden(String materialName, boolean value) {
    JsonObject material = materials.getOrDefault(materialName, new JsonObject()).object();
    material.set("hidden", Json.of(value));
    materials.put(materialName, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void setHidden(BlockSpec blockSpec, boolean value) {
    JsonObject material = paletteMaterials.getOrDefault(blockSpec, new JsonObject()).object();
    material.set("hidden", Json.of(value));
    paletteMaterials.put(blockSpec, material);
    refresh(ResetReason.MATERIALS_CHANGED);
  }

  public void applyToAllOfType(BlockSpec blockSpec) {
    String name = blockSpec.toBlock().name;
    JsonValue object = paletteMaterials.get(blockSpec);
    if (object != null) {
      palette.blockSpecs().forEach(blockSpec1 -> {
        if (palette.getBlockFromBlockSpec(blockSpec1).name.equals(name)) {
          paletteMaterials.put(blockSpec1, object.copy());
        }
      });
      refresh(ResetReason.MATERIALS_CHANGED);
    }
  }

  public int getYClipMin() {
    return yClipMin;
  }

  public void setYClipMin(int yClipMin) {
    this.yClipMin = yClipMin;
  }

  public int getYClipMax() {
    return yClipMax;
  }

  public void setYClipMax(int yClipMax) {
    this.yClipMax = yClipMax;
  }

  public int getYMin() {
    return this.yMin;
  }

  public int getYMax() {
    return this.yMax;
  }

  public Grid getEmitterGrid() {
    return emitterGrid;
  }

  public String getOctreeImplementation() {
    return octreeImplementation;
  }

  public void setOctreeImplementation(String octreeImplementation) {
    this.octreeImplementation = octreeImplementation;
  }

  public String getBvhImplementation() {
    return entities.getBvhImplementation();
  }

  public void setBvhImplementation(String bvhImplementation) {
    entities.setBvhImplementation(bvhImplementation);
  }

  public String getBiomeStructureImplementation() {
    return biomeStructureImplementation;
  }

  public void setBiomeStructureImplementation(String biomeStructureImplementation) {
    this.biomeStructureImplementation = biomeStructureImplementation;
  }


  @PluginApi
  public Octree getWorldOctree() {
    return worldOctree;
  }

  @Deprecated
  @PluginApi
  public Octree getWaterOctree() {
    return getWorldOctree();
  }

  public EmitterSamplingStrategy getEmitterSamplingStrategy() {
    return emitterSamplingStrategy;
  }

  public void setEmitterSamplingStrategy(EmitterSamplingStrategy emitterSamplingStrategy) {
    if(this.emitterSamplingStrategy != emitterSamplingStrategy) {
      this.emitterSamplingStrategy = emitterSamplingStrategy;
      refresh();
    }
  }

  public int getGridSize() {
    return gridSize;
  }

  public void setGridSize(int gridSize) {
    this.gridSize = gridSize;
  }

  public boolean isPreventNormalEmitterWithSampling() {
    return preventNormalEmitterWithSampling;
  }

  public void setPreventNormalEmitterWithSampling(boolean preventNormalEmitterWithSampling) {
    if (preventNormalEmitterWithSampling != this.preventNormalEmitterWithSampling) {
      this.preventNormalEmitterWithSampling = preventNormalEmitterWithSampling;
      refresh();
    }
  }

  public void setAnimationTime(double animationTime) {
    this.animationTime = animationTime;
    refresh();
  }

  public double getAnimationTime() {
    return animationTime;
  }

  public void setRenderer(String renderer) {
    if (!renderer.equals(this.renderer)) {
      this.renderer = renderer;
      refresh();
    }
  }

  public String getRenderer() {
    return renderer;
  }

  public void setPreviewRenderer(String previewRenderer) {
    if (!previewRenderer.equals(this.previewRenderer)) {
      this.previewRenderer = previewRenderer;
      refresh();
    }
  }

  public String getPreviewRenderer() {
    return previewRenderer;
  }

  public boolean isLoading() {
    return isLoading;
  }

  /**
   * Add additional data.
   * Additional data is not used by chunky but can be used by plugins
   */
  @PluginApi
  public void setAdditionalData(String name, JsonValue value) {
    additionalData.set(name, value);
  }

  /**
   * Retrieve additional data
   * Additional data is not used by chunky but can be used by plugins
   */
  @PluginApi
  public JsonValue getAdditionalData(String name) {
    return additionalData.get(name);
  }

  /**
   * Get the world of this scene, or EmptyWorld.INSTANCE if it is unknown.
   */
  public World getWorld() {
    return loadedWorld;
  }

  public WaterShadingStrategy getWaterShadingStrategy() {
    return waterShadingStrategy;
  }

  public void setWaterShadingStrategy(WaterShadingStrategy waterShadingStrategy) {
    this.waterShadingStrategy = waterShadingStrategy;
    setCurrentWaterShader(waterShadingStrategy);
    refresh();
  }

  public WaterShader getCurrentWaterShader() {
    return currentWaterShader;
  }
  private void setCurrentWaterShader(WaterShadingStrategy waterShadingStrategy) {
    currentWaterShader = getWaterShader(waterShadingStrategy);
  }

  private WaterShader getWaterShader(WaterShadingStrategy waterShadingStrategy) {
    switch (waterShadingStrategy) {
      case STILL:
        return stillWaterShader;
      case TILED_NORMALMAP:
        return legacyWaterShader;
      default:
        return simplexWaterShader;
    }
  }

  public boolean getHideUnknownBlocks() {
    return this.hideUnknownBlocks;
  }

  public void setHideUnknownBlocks(boolean hideUnknownBlocks) {
    this.hideUnknownBlocks = hideUnknownBlocks;
  }
}
