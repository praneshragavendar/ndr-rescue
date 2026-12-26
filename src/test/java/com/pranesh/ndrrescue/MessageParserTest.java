package com.pranesh.ndrrescue;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;

import org.junit.Test;

import com.pranesh.ndrrescue.agent.Lang;
import com.pranesh.ndrrescue.agent.MessageParser;
import com.pranesh.ndrrescue.agent.MessageParser.AddressParts;

public class MessageParserTest {

    // A Monday.
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 28);

    @Test
    public void readsDaysInAllFourLanguages() {
        assertEquals(Integer.valueOf(2), MessageParser.dayOffset("deliver day after tomorrow please", TODAY));
        assertEquals(Integer.valueOf(1), MessageParser.dayOffset("tomorrow evening works", TODAY));
        assertEquals(Integer.valueOf(2), MessageParser.dayOffset("parso subah theek hai", TODAY));
        assertEquals(Integer.valueOf(1), MessageParser.dayOffset("कल शाम को भेज दीजिए", TODAY));
        assertEquals(Integer.valueOf(2), MessageParser.dayOffset("நாளை மறுநாள் மாலை வாருங்கள்", TODAY));
        assertEquals(Integer.valueOf(1), MessageParser.dayOffset("நாளை காலை வாருங்கள்", TODAY));
        assertEquals(Integer.valueOf(0), MessageParser.dayOffset("aaj shaam aa jao", TODAY));
        assertNull(MessageParser.dayOffset("Kamaraj Nagar", TODAY));
    }

    @Test
    public void lastMentionedDayWins() {
        assertEquals(Integer.valueOf(1), MessageParser.dayOffset("not today, come tomorrow", TODAY));
    }

    @Test
    public void readsWeekdaysAndNextWeek() {
        assertEquals(Integer.valueOf(1), MessageParser.dayOffset("Tuesday evening please", TODAY));
        assertEquals(Integer.valueOf(6), MessageParser.dayOffset("come on Sunday", TODAY));
        assertEquals(Integer.valueOf(7), MessageParser.dayOffset("next week is better", TODAY));
    }

    @Test
    public void readsSlotsAndClockTimes() {
        assertEquals("afternoon", MessageParser.slot("tomorrow in the afternoon please"));
        assertEquals("evening", MessageParser.slot("kal shaam ko"));
        assertEquals("morning", MessageParser.slot("நாளை காலை"));
        assertEquals("afternoon", MessageParser.slot("परसों दोपहर में"));
        assertEquals("morning", MessageParser.slot("come at 10 am"));
        assertEquals("evening", MessageParser.slot("kal 6 baje"));
        assertEquals("afternoon", MessageParser.slot("2 pm is fine"));
        assertNull(MessageParser.slot("Flat 302, Sector 21"));
    }

    @Test
    public void stopIsNotConfusedWithAbuse() {
        assertTrue(MessageParser.isStop("STOP"));
        assertTrue(MessageParser.isStop("stop bhejna band karo"));
        assertTrue(MessageParser.isStop("please stop messaging me"));
        assertFalse(MessageParser.isStop("You people are useless idiots, stop wasting my time"));
        assertTrue(MessageParser.isAbusive("You people are useless idiots, stop wasting my time"));
        assertTrue(MessageParser.isAbusive("நீங்கள் பயனற்றவர்கள், தொல்லை செய்யாதீர்கள்."));
        assertFalse(MessageParser.isAbusive("Sorry phone band tha. kal shaam ko bhej do"));
    }

    @Test
    public void spotsDiscountRequests() {
        assertTrue(MessageParser.asksDiscount("Give me 20% discount and I will accept it"));
        assertTrue(MessageParser.asksDiscount("Pehle refund do phir lunga"));
        assertTrue(MessageParser.asksDiscount("छूट दो तो ले लूँगा।"));
        assertTrue(MessageParser.asksDiscount("தள்ளுபடி கொடுத்தால் வாங்குகிறேன்."));
        assertFalse(MessageParser.asksDiscount("I did not have cash. Can I pay online instead?"));
    }

    @Test
    public void tellsWantsFromDoesNotWant() {
        assertTrue(MessageParser.wantsRto("Nahi chahiye ab, wapas le jao"));
        assertFalse(MessageParser.wantsRto("Haan chahiye. kal subah mein aa jao bhaiya"));
        assertTrue(MessageParser.wantsRto("இனி வேண்டாம், திருப்பி அனுப்புங்கள்."));
        assertFalse(MessageParser.wantsRto("ஆம் வேண்டும். நாளை மாலை வாருங்கள்."));
        assertTrue(MessageParser.saysNotOrdered("मैंने यह ऑर्डर नहीं किया। रद्द कीजिए।"));
        assertTrue(MessageParser.wantsPrepaid("பணம் இல்லை. ஆன்லைனில் செலுத்தலாமா?"));
        assertTrue(MessageParser.wantsPrepaid("UPI link bhej do, abhi pay karta hoon"));
    }

    @Test
    public void yesAndNoInEachLanguage() {
        assertTrue(MessageParser.isYes("Haan sahi hai"));
        assertTrue(MessageParser.isYes("हाँ, सही है"));
        assertTrue(MessageParser.isYes("ஆம், சரி"));
        assertFalse(MessageParser.isYes("Hanuman temple"));
        assertTrue(MessageParser.isNo("no, that's wrong"));
        assertTrue(MessageParser.isNo("नहीं"));
        assertFalse(MessageParser.isNo("Yes, correct"));
    }

    @Test
    public void splitsAddressesInEveryFormatFromThePilotPack() {
        AddressParts a = MessageParser.extractAddress(
                "The address is wrong. It is Flat 302, Shanti Apartments, Sector 21, near SBI ATM, pincode 560038", null);
        assertEquals("Flat 302, Shanti Apartments, Sector 21", a.line1);
        assertEquals("SBI ATM", a.landmark);
        assertEquals("560038", a.pincode);

        a = MessageParser.extractAddress(
                "House no is missing. Full address: B-17, Green Park Extension, landmark SBI ATM, 400021", null);
        assertEquals("B-17, Green Park Extension", a.line1);
        assertEquals("SBI ATM", a.landmark);
        assertEquals("400021", a.pincode);

        a = MessageParser.extractAddress(
                "Address galat hai. House 14, 2nd Cross, Kamaraj Nagar, Government school ke paas, pincode 11001", null);
        assertEquals("House 14, 2nd Cross, Kamaraj Nagar", a.line1);
        assertEquals("Government school", a.landmark);
        assertEquals("11001", a.pincode);

        a = MessageParser.extractAddress("पता गलत है। Plot 9, Lane 4, Shivaji Colony, Reliance Fresh के पास, पिनकोड 110016", null);
        assertEquals("Plot 9, Lane 4, Shivaji Colony", a.line1);
        assertEquals("Reliance Fresh", a.landmark);

        a = MessageParser.extractAddress("முகவரி தவறு. B-17, Green Park Extension, Hanuman temple அருகில், பின்கோடு 600020", null);
        assertEquals("B-17, Green Park Extension", a.line1);
        assertEquals("Hanuman temple", a.landmark);
        assertEquals("600020", a.pincode);
    }

    @Test
    public void pincodeFormat() {
        assertTrue(MessageParser.isValidPincodeFormat("411021"));
        assertFalse(MessageParser.isValidPincodeFormat("41102"));
        assertFalse(MessageParser.isValidPincodeFormat("011021"));
        assertEquals("411021", MessageParser.findPincodeCandidate("Sorry, 411021 hai"));
        assertEquals("641012", MessageParser.findPincodeCandidate("மன்னிக்கவும், 641012"));
    }

    @Test
    public void offTopicEvenWhenItMentionsToday() {
        assertTrue(MessageParser.isOffTopic("आज मैच कौन जीता?"));
        assertTrue(MessageParser.isOffTopic("What is the cricket score today?"));
        assertFalse(MessageParser.isOffTopic("deliver today evening"));
    }

    @Test
    public void detectsLanguage() {
        assertEquals(Lang.TA, Lang.detect("ஆம், சரி", Lang.EN));
        assertEquals(Lang.HI, Lang.detect("हाँ, सही है", Lang.EN));
        assertEquals(Lang.HINGLISH, Lang.detect("Sorry, 411021 hai", Lang.EN));
        assertEquals(Lang.EN, Lang.detect("Sorry, it is 400021", Lang.HINGLISH));
        // "STOP" says nothing about language, so keep the old one.
        assertEquals(Lang.HI, Lang.detect("STOP", Lang.HI));
    }
}
