package se.llbit.chunky.model.minecraft;

import se.llbit.chunky.model.Model;
import se.llbit.chunky.model.QuadModel;
import se.llbit.chunky.model.builder.QuadModelBuilder;
import se.llbit.chunky.resources.Texture;
import se.llbit.math.Quad;
import se.llbit.math.Vector3;
import se.llbit.math.Vector4;

public class IcicleModel extends QuadModel {

  private static final Texture[] sideTextures = new Texture[] {
    Texture.icicleTop, Texture.icicleTop, Texture.icicleSide, Texture.icicleSide, Texture.icicleSide,
    Texture.icicleSide, Texture.icicleSide, Texture.icicleSide, Texture.icicleSide, Texture.icicleSide
  };

  private static final Quad[] sideQuads = Model.join(
    new Quad[]{
      new Quad(
        new Vector3(0 / 16.0, 16 / 16.0, 16 / 16.0),
        new Vector3(16 / 16.0, 16 / 16.0, 16 / 16.0),
        new Vector3(0 / 16.0, 16 / 16.0, 0 / 16.0),
        new Vector4(0 / 16.0, 16 / 16.0, 1 - 16 / 16.0, 1 - 0 / 16.0)
      ),
      new Quad(
        new Vector3(0 / 16.0, 15.9 / 16.0, 0 / 16.0),
        new Vector3(16 / 16.0, 15.9 / 16.0, 0 / 16.0),
        new Vector3(0 / 16.0, 15.9 / 16.0, 16 / 16.0),
        new Vector4(0 / 16.0, 16 / 16.0, 16 / 16.0, 0 / 16.0)
      )
    },
    new Quad[]{
      new Quad(
        new Vector3(0 / 16.0, 16 / 16.0, 0 / 16.0),
        new Vector3(16 / 16.0, 16 / 16.0, 0 / 16.0),
        new Vector3(0 / 16.0, 0 / 16.0, 0 / 16.0),
        new Vector4(1 - 16 / 16.0, 1 - 0 / 16.0, 16 / 16.0, 0 / 16.0)
      ),
      new Quad(
        new Vector3(16 / 16.0, 16 / 16.0, 0.1 / 16.0),
        new Vector3(0 / 16.0, 16 / 16.0, 0.1 / 16.0),
        new Vector3(16 / 16.0, 0 / 16.0, 0.1 / 16.0),
        new Vector4(0 / 16.0, 16 / 16.0, 16 / 16.0, 0 / 16.0)
      )
    },
    new Quad[]{
      new Quad(
        new Vector3(0 / 16.0, 16 / 16.0, 15.9 / 16.0),
        new Vector3(16 / 16.0, 16 / 16.0, 15.9 / 16.0),
        new Vector3(0 / 16.0, 0 / 16.0, 15.9 / 16.0),
        new Vector4(0 / 16.0, 16 / 16.0, 16 / 16.0, 0 / 16.0)
      ),
      new Quad(
        new Vector3(16 / 16.0, 16 / 16.0, 16 / 16.0),
        new Vector3(0 / 16.0, 16 / 16.0, 16 / 16.0),
        new Vector3(16 / 16.0, 0 / 16.0, 16 / 16.0),
        new Vector4(16 / 16.0, 0 / 16.0, 16 / 16.0, 0 / 16.0)
      )
    },
    new Quad[]{
      new Quad(
        new Vector3(0 / 16.0, 16 / 16.0, 16 / 16.0),
        new Vector3(0 / 16.0, 16 / 16.0, 0 / 16.0),
        new Vector3(0 / 16.0, 0 / 16.0, 16 / 16.0),
        new Vector4(16 / 16.0, 0 / 16.0, 16 / 16.0, 0 / 16.0)
      ),
      new Quad(
        new Vector3(0.1 / 16.0, 16 / 16.0, 0 / 16.0),
        new Vector3(0.1 / 16.0, 16 / 16.0, 16 / 16.0),
        new Vector3(0.1 / 16.0, 0 / 16.0, 0 / 16.0),
        new Vector4(0 / 16.0, 16 / 16.0, 16 / 16.0, 0 / 16.0)
      )
    },
    new Quad[]{
      new Quad(
        new Vector3(15.9 / 16.0, 16 / 16.0, 16 / 16.0),
        new Vector3(15.9 / 16.0, 16 / 16.0, 0 / 16.0),
        new Vector3(15.9 / 16.0, 0 / 16.0, 16 / 16.0),
        new Vector4(0 / 16.0, 16 / 16.0, 16 / 16.0, 0 / 16.0)
      ),
      new Quad(
        new Vector3(16 / 16.0, 16 / 16.0, 0 / 16.0),
        new Vector3(16 / 16.0, 16 / 16.0, 16 / 16.0),
        new Vector3(16 / 16.0, 0 / 16.0, 0 / 16.0),
        new Vector4(0 / 16.0, 16 / 16.0, 16 / 16.0, 0 / 16.0)
      )
    }
  );

  private static final Quad[] crossQuads = Model.join(
    Model.rotateY(
      new Quad[]{
        new Quad(
          new Vector3(-2.182 / 16.0, 16 / 16.0, 8 / 16.0),
          new Vector3(18.182 / 16.0, 16 / 16.0, 8 / 16.0),
          new Vector3(-2.182 / 16.0, 0 / 16.0, 8 / 16.0),
          new Vector4(16 / 16.0, 0 / 16.0, 16 / 16.0, 0 / 16.0)
        ),
        new Quad(
          new Vector3(18.182 / 16.0, 16 / 16.0, 8 / 16.0),
          new Vector3(-2.182 / 16.0, 16 / 16.0, 8 / 16.0),
          new Vector3(18.182 / 16.0, 0 / 16.0, 8 / 16.0),
          new Vector4(16 / 16.0, 0 / 16.0, 16 / 16.0, 0 / 16.0)
        )
      },
      Math.toRadians(45)
    ),
    Model.rotateY(
      new Quad[]{
        new Quad(
          new Vector3(8 / 16.0, 16 / 16.0, 18.182 / 16.0),
          new Vector3(8 / 16.0, 16 / 16.0, -2.182 / 16.0),
          new Vector3(8 / 16.0, 0 / 16.0, 18.182 / 16.0),
          new Vector4(16 / 16.0, 0 / 16.0, 16 / 16.0, 0 / 16.0)
        ),
        new Quad(
          new Vector3(8 / 16.0, 16 / 16.0, -2.182 / 16.0),
          new Vector3(8 / 16.0, 16 / 16.0, 18.182 / 16.0),
          new Vector3(8 / 16.0, 0 / 16.0, -2.182 / 16.0),
          new Vector4(16 / 16.0, 0 / 16.0, 16 / 16.0, 0 / 16.0)
        )
      },
      Math.toRadians(45)
    )
  );

  private final Quad[] quads;
  private final Texture[] textures;

  public IcicleModel(String thickness, String verticalDirection, boolean attached) {
    QuadModelBuilder builder = new QuadModelBuilder();
    builder.addModel(crossQuads, switch (thickness) {
      case "base" -> Texture.icicleBase;
      case "middle" -> Texture.icicleMiddle;
      case "frustum" -> Texture.icicleFrustum;
      case "tip_merge" -> Texture.icicleTipMerge;
      default -> Texture.icicleTip;
    });
    if (attached) {
      builder.addModel(sideQuads, sideTextures);
    }
    if (verticalDirection.equals("down")) {
      quads = builder.getQuads();
    } else {
      quads = Model.rotateX(Model.rotateX(builder.getQuads()));
    }
    textures = builder.getTextures();
  }

  @Override
  public Quad[] getQuads() {
    return quads;
  }

  @Override
  public Texture[] getTextures() {
    return textures;
  }
}
