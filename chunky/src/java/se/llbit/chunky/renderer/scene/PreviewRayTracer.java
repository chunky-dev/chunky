/* Copyright (c) 2013-2022 Jesper Öqvist <jesper@llbit.se>
 * Copyright (c) 2013-2022 Chunky contributors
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

import se.llbit.chunky.block.minecraft.Air;
import se.llbit.chunky.block.MinecraftBlock;
import se.llbit.chunky.block.minecraft.Water;
import se.llbit.chunky.renderer.WorkerState;
import se.llbit.math.Ray;
import se.llbit.math.Vector3;
import se.llbit.math.Vector4;

/**
 * @author Jesper Öqvist <jesper@llbit.se>
 */
public class PreviewRayTracer implements RayTracer {

  /**
   * Do a quick preview ray tracing for the current ray.
   */
  @Override public void trace(Scene scene, WorkerState state) {
    Ray ray = state.ray;
    if (scene.isInWater(ray)) {
      ray.setCurrentMaterial(Water.INSTANCE);
    } else {
      ray.setCurrentMaterial(Air.INSTANCE);
    }
    while (true) {
      if (!nextIntersection(scene, ray)) {
        if (mapIntersection(scene, ray)) {
          break;
        }
        break;
      } else if (ray.getCurrentMaterial() != Air.INSTANCE && ray.color.w > 0) {
        break;
      } else {
        ray.o.scaleAdd(Ray.OFFSET, ray.d);
      }
    }

    if (ray.getCurrentMaterial() == Air.INSTANCE) {
      scene.sky.getApparentSkyColor(ray, true);
    } else {
      scene.sun.flatShading(ray);
    }
  }

  /**
   * Calculate sky occlusion.
   * @return occlusion value (1 = occluded, 0 = transparent)
   */
  public static double skyOcclusion(Scene scene, WorkerState state) {
    Ray ray = state.ray;
    double occlusion = 1.0;
    while (true) {
      if (!nextIntersection(scene, ray)) {
        break;
      } else {
        occlusion *= (1 - ray.color.w);
        if (occlusion == 0) {
          return 1; // occlusion can't become > 0 anymore
        }
        ray.o.scaleAdd(Ray.OFFSET, ray.d);
      }
    }
    return 1 - occlusion;
  }

  /**
   * Find next ray intersection.
   * @return true if intersected, false if no intersection has been found
   */
  public static boolean nextIntersection(Scene scene, Ray ray) {
    return nextIntersection(scene, ray, Double.POSITIVE_INFINITY);
  }

  /**
   * Find next ray intersection that is closer than the given distance. Intersections that are further away are
   * ignored, which allows to stop tracing early, e.g. for shadow rays towards a known target.
   *
   * @param maxDistance maximum distance from the current ray origin
   * @return true if intersected, false if no intersection has been found within {@code maxDistance}
   */
  public static boolean nextIntersection(Scene scene, Ray ray, double maxDistance) {
    ray.setPrevMaterial(ray.getCurrentMaterial(), ray.getCurrentData());
    ray.t = maxDistance;
    boolean hit = false;
    if (scene.sky().cloudsEnabled()) {
      hit = scene.sky().cloudIntersection(scene, ray);
    }
    if (scene.isWaterPlaneEnabled()) {
      hit = waterPlaneIntersection(scene, ray) || hit;
    }
    if (scene.intersect(ray)) {
      // Octree tracer handles updating distance.
      return true;
    }
    if (hit) {
      ray.distance += ray.t;
      ray.o.scaleAdd(ray.t, ray.d);
      scene.updateOpacity(ray);
      return true;
    } else {
      ray.setCurrentMaterial(Air.INSTANCE);
      return false;
    }
  }

  private static boolean waterPlaneIntersection(Scene scene, Ray ray) {
    double t = (scene.getEffectiveWaterPlaneHeight() - ray.o.y - scene.origin.y) / ray.d.y;
    // Check the distance first, it is cheaper than the chunk lookup below.
    // This also rejects rays parallel to the plane (t is infinite or NaN).
    if (!(t > 0 && t < ray.t)) {
      return false;
    }
    if (scene.getWaterPlaneChunkClip()) {
      if (scene.isChunkLoaded(
        (int) Math.floor(ray.o.x + t * ray.d.x),
        (int) Math.floor(ray.o.y + t * ray.d.y),
        (int) Math.floor(ray.o.z + t * ray.d.z)))
        return false;
    }
    ray.t = t;
    Water.INSTANCE.getColor(ray);
    if (ray.d.y < 0) {
      ray.setNormal(0, 1, 0);
      ray.setCurrentMaterial(scene.getPalette().water);
    } else {
      ray.setNormal(0, -1, 0);
      ray.setCurrentMaterial(Air.INSTANCE);
    }
    return true;
  }

  // Chunk pattern config
  private static final double chunkPatternLineWidth = 0.5; // in blocks
  private static final double chunkPatternLinePosition = 8 - chunkPatternLineWidth / 2;
  private static final Vector4 chunkPatternFillColor =
    new Vector4(0.8, 0.8, 0.8, 1.0);
  private static final Vector4 chunkPatternLineColor =
    new Vector4(0.25, 0.25, 0.25, 1.0);
  private static final Vector4 chunkPatternFillColorSubmerged =
    new Vector4(0.6, 0.6, 0.8, 1.0);
  private static final Vector4 chunkPatternLineColorSubmerged =
    new Vector4(0.05, 0.05, 0.25, 1.0);
  private static final double chunkPatternInsideOctreeColorFactor = 0.75;

  /**
   * Projects a chunk border pattern onto the bottom plane of the octree (yMin).
   * Changes colors for chunks inside the octree and submerged scenes.
   * Use only in preview mode - the ray should hit the sky in a real render.
   */
  private static boolean mapIntersection(Scene scene, Ray ray) {
    if (ray.d.y < 0) { // ray going below horizon
      double t = (scene.yMin - ray.o.y - scene.origin.y) / ray.d.y;
      if (t > 0 && t < ray.t) {
        Vector3 vec = new Vector3();
        vec.scaleAdd(t + Ray.OFFSET, ray.d, ray.o);
        // must be submerged if water plane is enabled otherwise ray already had collided with water
        boolean isSubmerged = scene.isWaterPlaneEnabled();
        boolean insideOctree = scene.isInsideOctree(vec);
        ray.t = t;
        ray.o.set(vec);
        double xm = ((ray.o.x) % 16.0 + 8.0) % 16.0;
        double zm = ((ray.o.z) % 16.0 + 8.0) % 16.0;
        if (
          (xm < chunkPatternLinePosition || xm > chunkPatternLinePosition + chunkPatternLineWidth) &&
            (zm < chunkPatternLinePosition || zm > chunkPatternLinePosition + chunkPatternLineWidth)
        ) { // chunk fill
          if (isSubmerged) {
            ray.color.set(chunkPatternFillColorSubmerged);
          } else {
            ray.color.set(chunkPatternFillColor);
          }
        } else { // chunk border
          if (isSubmerged) {
            ray.color.set(chunkPatternLineColorSubmerged);
          } else {
            ray.color.set(chunkPatternLineColor);
          }
        }
        if(insideOctree) {
          ray.color.scale(chunkPatternInsideOctreeColorFactor);
        }
        // handle like a solid horizontal plane
        ray.setCurrentMaterial(MinecraftBlock.STONE);
        ray.setNormal(0, 1, 0);
        return true;
      }
    }
    return false;
  }
}
