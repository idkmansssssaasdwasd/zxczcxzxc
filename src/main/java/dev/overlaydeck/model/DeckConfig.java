package dev.overlaydeck.model;

import java.util.ArrayList;
import java.util.List;

/** Root of overlaydeck.json. */
public class DeckConfig {
    public int version = 1;
    public float accentHue = 0.58f;
    public boolean aboveHud = true;
    public boolean snap = true;
    public boolean globalHidden = false;
    public boolean muteAll = false;
    public List<Overlay> overlays = new ArrayList<>();
}
