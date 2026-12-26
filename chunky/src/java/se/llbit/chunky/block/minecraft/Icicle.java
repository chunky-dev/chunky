package se.llbit.chunky.block.minecraft;

import se.llbit.chunky.block.AbstractModelBlock;
import se.llbit.chunky.model.minecraft.IcicleModel;
import se.llbit.chunky.resources.Texture;

public class Icicle extends AbstractModelBlock {
  private final String description;

  public Icicle(String thickness, String verticalDirection, boolean attached) {
    super("icicle", Texture.icicleTop);
    description = "thickness=" + thickness + ", vertical_direction=" + verticalDirection + ", attached=" + attached;
    model = new IcicleModel(thickness, verticalDirection, attached);
  }

  @Override
  public String description() {
    return description;
  }
}
