package com.slasher.app;

import org.junit.Test;
import static org.junit.Assert.*;

public class HostedAccountOriginTest {
    @Test public void acceptsUsAndEuPythonAnywhereAddresses() {
        assertEquals("https://slasher.pythonanywhere.com",
                HostedAccountOrigin.normalize("HTTPS://Slasher.PythonAnywhere.com/"));
        assertEquals("https://slasher.eu.pythonanywhere.com",
                HostedAccountOrigin.normalize("https://slasher.eu.pythonanywhere.com"));
    }

    @Test public void rejectsLookalikesAndNonOriginInputs() {
        for (String input : new String[] {"http://slasher.pythonanywhere.com",
                "https://slasher.pythonanywhere.com.example.org", "https://pythonanywhere.com",
                "https://slasher.pythonanywhere.com@other.example", "https://slasher.pythonanywhere.com:8443",
                "https://slasher.pythonanywhere.com/path", "https://slasher.pythonanywhere.com?debug",
                "https://slasher.pythonanywhere.com#debug"}) {
            assertNull(input, HostedAccountOrigin.normalize(input));
        }
    }
}
