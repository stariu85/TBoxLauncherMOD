package vad.dashing.dclwm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;

import org.junit.Test;

public final class ClientTest {
    @Test
    public void parseTaskPreservesVirtualDisplayId() {
        WindowTask source = new WindowTask(
                3, 4, "com.example.app", "Main", "fullscreen",
                0, 0, 1400, 900, 0, 0, 1400, 900, true, 7);

        WindowTask parsed = Client.parseTask(source.format());

        assertNotNull(parsed);
        assertEquals(7, parsed.displayId);
        assertEquals("com.example.app", parsed.packageName);
    }

    @Test
    public void parseTaskDefaultsLegacyResponseToDefaultDisplay() {
        WindowTask parsed = Client.parseTask(
                "task id=3 stack=4 pkg=com.example.app activity=Main mode=fullscreen "
                        + "bounds=0,0,1400,900 visible=1");

        assertNotNull(parsed);
        assertEquals(0, parsed.displayId);
    }
}
