package dev.overlaydeck.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import dev.overlaydeck.model.DeckConfig;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class ConfigStore {
   public static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
   private static final Logger LOG = LoggerFactory.getLogger("overlaydeck");

   private ConfigStore() {
   }

   public static Path file() {
      return FabricLoader.getInstance().getConfigDir().resolve("overlaydeck.json");
   }

   public static Path cacheDir() {
      return FabricLoader.getInstance().getConfigDir().resolve("overlaydeck").resolve("cache");
   }

   public static DeckConfig load() {
      Path f = file();

      try {
         if (Files.exists(f)) {
            try (Reader r = Files.newBufferedReader(f)) {
               DeckConfig c = (DeckConfig)GSON.fromJson(r, DeckConfig.class);
               if (c != null) {
                  if (c.overlays == null) {
                     c.overlays = new ArrayList<>();
                  }

                  c.overlays.removeIf(o -> o == null);
                  return c;
               }

               return new DeckConfig();
            }
         }
      } catch (Exception var7) {
         LOG.warn("Could not read overlaydeck.json, keeping a .bad copy", var7);

         try {
            Files.move(f, f.resolveSibling("overlaydeck.json.bad"), StandardCopyOption.REPLACE_EXISTING);
         } catch (Exception var4) {
         }
      }

      return new DeckConfig();
   }

   public static void save(DeckConfig c) {
      Path f = file();
      Path tmp = f.resolveSibling("overlaydeck.json.tmp");

      try {
         Files.createDirectories(f.getParent());

         try (Writer w = Files.newBufferedWriter(tmp)) {
            GSON.toJson(c, w);
         }

         try {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
         } catch (AtomicMoveNotSupportedException var7) {
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
         }
      } catch (Exception var9) {
         LOG.warn("Could not save overlaydeck.json", var9);
      }
   }
}
