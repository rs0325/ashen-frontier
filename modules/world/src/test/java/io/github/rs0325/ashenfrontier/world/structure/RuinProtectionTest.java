package io.github.rs0325.ashenfrontier.world.structure;

import com.google.gson.JsonParser;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RuinProtectionTest {
    @Test
    void everyObjectCoordinateFormatProtectsItsCell() {
        for(String fields:new String[]{
                "\"reservation_xz\":[10,20,11,21]", "\"bounds\":[10,64,20,10,64,20]",
                "\"columns\":[[10,20,64,64]]", "\"outline_xz\":[[10,20],[11,20],[10,21]]",
                "\"placements\":[{\"xyz\":[10,64,20]}]", "\"positions\":[[10,64,20]]",
                "\"portal_x_y_z\":[10,64,20]", "\"intake_xyz\":[10,64,20]", "\"standing_xyz\":[10,64,20]",
                "\"access_x_z_support_y\":[[10,20,63.5]]",
                "\"initial_stock\":{\"proposed_handoff_x_y_z\":[10,64,20]}",
                "\"initial_stock\":{\"existing_connection_x_y_z\":[10,64,20]}",
                "\"parts\":[{\"origin\":[10,64,20]}]"}) {
            var input=JsonParser.parseString("{\"objects\":[{\"horizontal_margin_B\":0,"+fields+"}],\"gathering_access\":[],\"resource_access\":[]}").getAsJsonObject();
            assertTrue(RuinProtection.intersects(new BoundingBox(10,64,20,10,64,20),RuinProtection.read(input)),fields);
        }
    }

    @Test
    void accessSupportHeadroomAndRayAreProtectedForBothKinds() {
        for(String kind:new String[]{"gathering_access","resource_access"}) {
            var input=JsonParser.parseString("{\"objects\":[],\"gathering_access\":[],\"resource_access\":[]}").getAsJsonObject();
            input.getAsJsonArray(kind).add(JsonParser.parseString("{\"xyz\":[-100,64,-100],\"standing_x_z_support_y\":[-100,-100,63.5],\"eye_xyz\":[0,65,20],\"aim_xyz\":[30,64,20]}"));
            var boxes=RuinProtection.read(input);
            assertTrue(RuinProtection.intersects(new BoundingBox(-100,63,-100,-100,66,-100),boxes),kind);
            assertTrue(RuinProtection.intersects(new BoundingBox(10,64,20,10,65,20),boxes),kind);
            assertFalse(RuinProtection.intersects(new BoundingBox(100,64,100,100,64,100),boxes),kind);
        }
    }
}
