package dev.overlaydeck.model;

import java.util.ArrayList;
import java.util.List;

public class DeckConfig {
   public int version = 1;
   public float accentHue = 0.58F;
   public boolean aboveHud = true;
   public boolean snap = true;
   public boolean globalHidden = false;
   public List<Overlay> overlays = new ArrayList<>();
}
