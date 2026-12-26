package com.pranesh.ndrrescue;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.pranesh.ndrrescue.util.Masker;

public class MaskerTest {

    @Test
    public void removesPhoneNameAndDigitsBeforeTheLlm() {
        String masked = Masker.forLlm("This is Kavya Sharma, call me on 9167021521, flat 302", "Kavya Sharma");
        assertFalse(masked.contains("9167021521"));
        assertFalse(masked.contains("Kavya"));
        assertFalse(masked.contains("Sharma"));
        assertFalse(masked.matches(".*\\d.*"));
        assertTrue(masked.contains("[PHONE]"));
        assertTrue(masked.contains("[NAME]"));
    }

    @Test
    public void masksPhoneForTheConsole() {
        assertEquals("******1521", Masker.maskPhone("9167021521"));
    }
}
