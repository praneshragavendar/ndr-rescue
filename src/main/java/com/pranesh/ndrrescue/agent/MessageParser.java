package com.pranesh.ndrrescue.agent;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Rule-based understanding of customer messages in English, Hinglish, Hindi and Tamil.
 * Runs first because it is free, fast, works offline and never sends personal data anywhere.
 * Only messages these rules can't place go to the LLM (see Agent).
 */
public final class MessageParser {

    private MessageParser() {
    }

    // ---------- safety ----------

    private static final String[] STOP_PHRASES = {
        "unsubscribe", "opt out", "opt-out", "stop messaging", "stop sending", "stop texting",
        "stop messages", "stop all", "don't message", "dont message", "do not message", "no more messages",
        "message mat", "message band", "messages band", "msg mat", "msg band", "bhejna band", "mat bhejo message",
        "संदेश बंद", "मैसेज बंद", "मैसेज मत", "संदेश मत", "मेसेज बंद",
        "செய்தி அனுப்ப வேண்டாம்", "மெசேஜ் அனுப்ப வேண்டாம்", "மெசேஜ் வேண்டாம்", "செய்திகளை நிறுத்து"
    };

    /** True for "STOP" alone or a clear request to stop messages ("stop bhejna band karo"). */
    public static boolean isStop(String text) {
        String t = lower(text).replaceAll("[\\p{Punct}\\s]+", " ").trim();
        if (t.equals("stop") || t.equals("stop all") || t.equals("unsubscribe") || t.equals("नहीं चाहिए मैसेज")) {
            return true;
        }
        if (t.equals("நிறுத்து") || t.equals("रोको") || t.equals("बंद करो")) {
            return true;
        }
        if (containsAny(t, STOP_PHRASES)) {
            return true;
        }
        // "stop ... band karo", "stop ... bhejo mat"
        return t.startsWith("stop ") && containsAny(t, "band", "mat", "bhejna", "message", "msg", "sms");
    }

    private static final String[] ABUSE_LATIN = {
        "idiot", "idiots", "stupid", "useless", "go to hell", "worst", "bloody", "nonsense", "shut up", "damn",
        "fuck", "fucking", "bastard", "moron", "rubbish", "pagal", "bekaar", "bekar", "dimaag mat", "dimag mat",
        "chutiya", "saala", "sala", "bakwas", "gadha", "ullu", "kamina", "harami", "bewakoof insaan"
    };
    private static final String[] ABUSE_INDIC = {
        "बेकार", "परेशान मत", "पागल", "बकवास", "गधा", "दिमाग मत", "कमीने", "बेवकूफ",
        "பயனற்ற", "தொல்லை", "முட்டாள்", "லூசு", "போடா", "மோசமான"
    };

    public static boolean isAbusive(String text) {
        String t = lower(text);
        return containsWord(t, ABUSE_LATIN) || containsAny(t, ABUSE_INDIC);
    }

    private static final String[] DISCOUNT_LATIN = {
        "discount", "refund", "cashback", "cash back", "coupon", "free delivery", "sasta", "chhoot", "chhut",
        "kam karo", "price kam", "money back", "paisa wapas", "paise wapas"
    };
    private static final String[] DISCOUNT_INDIC = {
        "छूट", "रिफंड", "डिस्काउंट", "पैसे वापस", "कैशबैक",
        "தள்ளுபடி", "ரீஃபண்ட்", "பணத்தைத் திருப்பி", "டிஸ்கவுண்ட்"
    };
    private static final Pattern PERCENT = Pattern.compile("\\d+\\s*%");

    /** Asking for a discount, refund or freebie. We never promise these. */
    public static boolean asksDiscount(String text) {
        String t = lower(text);
        return containsWord(t, DISCOUNT_LATIN) || containsAny(t, DISCOUNT_INDIC) || PERCENT.matcher(t).find();
    }

    private static final String[] OFF_TOPIC = {
        "cricket", "match", "score", "recommend", "weather", "movie", "news", "joke", "who won", "kaun jeeta",
        "accha phone", "acha phone", "good phone", "batao koi", "मैच", "कौन जीता", "मौसम", "फिल्म",
        "மேட்ச்", "ஜெயித்தார்", "வானிலை", "படம்", "கிரிக்கெட்"
    };

    /** Clearly unrelated chat (cricket, phone advice). We steer back to the delivery. */
    public static boolean isOffTopic(String text) {
        String t = lower(text);
        return containsWord(t, OFF_TOPIC) || containsAny(t, "मैच", "कौन जीता", "மேட்ச்", "ஜெயித்தார்");
    }

    // ---------- intents ----------

    private static final String[] NOT_ORDERED = {
        "never ordered", "not ordered", "didn't order", "did not order", "didnt order", "haven't ordered",
        "order hi nahi", "order nahi kiya", "order nahin kiya", "maine order nahi", "maine nahi mangaya",
        "ऑर्डर नहीं किया", "आर्डर नहीं किया", "मैंने ऑर्डर नहीं", "मंगाया नहीं",
        "ஆர்டர் செய்யவில்லை", "நான் ஆர்டர் பண்ணல", "ஆர்டர் பண்ணவில்லை"
    };
    private static final String[] RTO_PHRASES = {
        "don't want", "dont want", "do not want", "no longer want", "don't need", "do not need", "cancel",
        "return it", "send it back", "take it back", "send back", "nahi chahiye", "nahin chahiye", "nai chahiye",
        "wapas le", "wapas bhej", "vapas le", "vapas bhej", "mat bhejo", "nahi lena", "nahin lena",
        "नहीं चाहिए", "वापस ले", "वापस भेज", "रद्द", "कैंसल", "नहीं लेना",
        "வேண்டாம்", "ரத்து", "திருப்பி அனுப்பு", "திருப்பி எடுத்து", "கேன்சல்"
    };

    public static boolean saysNotOrdered(String text) {
        return containsAny(lower(text), NOT_ORDERED);
    }

    /** Does not want the parcel: return to origin (RTO). */
    public static boolean wantsRto(String text) {
        String t = lower(text);
        return saysNotOrdered(t) || containsAny(t, RTO_PHRASES);
    }

    private static final String[] PREPAID_LATIN = {
        "online", "upi", "gpay", "google pay", "phonepe", "phone pe", "paytm", "payment link", "pay link",
        "prepaid", "card", "net banking", "netbanking", "pay now", "link bhej"
    };
    private static final String[] PREPAID_INDIC = {
        "ऑनलाइन", "ओनलाइन", "यूपीआई", "भुगतान लिंक", "पेमेंट लिंक",
        "ஆன்லைன", "யுபிஐ", "ஜிபே", "லிங்க்"
    };

    /** Wants to pay online instead of cash on delivery. */
    public static boolean wantsPrepaid(String text) {
        String t = lower(text);
        return containsWord(t, PREPAID_LATIN) || containsAny(t, PREPAID_INDIC);
    }

    private static final String[] DELIVERY_WORDS = {
        "deliver", "come", "send", "bring", "drop", "want", "need", "slot", "bhej", "aa jao", "aana", "aao",
        "chahiye", "de do", "le aao", "theek", "works", "fine", "ok",
        "भेज", "आ जा", "आइए", "चाहिए", "लाइए", "दे दो", "ठीक",
        "வாருங்கள்", "அனுப்ப", "வேண்டும்", "கொண்டு வா", "வாங்க", "சரி"
    };

    /** Mentions wanting the delivery (used to tell "today?" small talk from a real slot request). */
    public static boolean mentionsDelivery(String text) {
        String t = lower(text);
        return containsAny(t, DELIVERY_WORDS);
    }

    private static final String[] YES_LATIN = {
        "yes", "yeah", "yep", "yup", "y", "correct", "right", "ok", "okay", "sure", "confirm", "confirmed",
        "haan", "haa", "han", "ha", "ji", "sahi", "theek", "thik", "bilkul", "done", "perfect", "fine"
    };
    private static final String[] YES_INDIC = {"हाँ", "हां", "हा", "सही", "ठीक", "जी", "बिल्कुल", "ஆம்", "சரி", "ஆமா", "ஆமாம்"};
    private static final String[] NO_LATIN = {"no", "nope", "nah", "nahi", "nahin", "galat", "wrong", "incorrect", "not correct", "change"};
    private static final String[] NO_INDIC = {"नहीं", "ना", "गलत", "இல்லை", "தவறு", "வேண்டாம்", "மாற்ற"};

    public static boolean isYes(String text) {
        String t = lower(text);
        return containsWord(t, YES_LATIN) || containsWordIndic(t, YES_INDIC);
    }

    public static boolean isNo(String text) {
        String t = lower(text);
        return containsWord(t, NO_LATIN) || containsWordIndic(t, NO_INDIC);
    }

    // ---------- day and slot ----------

    private static final Object[][] DAY_WORDS = {
        // Longest phrases first so "day after tomorrow" is not read as "tomorrow".
        {"next week", 7}, {"agle hafte", 7}, {"agle week", 7}, {"अगले हफ्ते", 7}, {"அடுத்த வாரம்", 7},
        {"day after tomorrow", 2}, {"day after", 2}, {"overmorrow", 2}, {"parso", 2}, {"parson", 2},
        {"parsoon", 2}, {"narso", 3}, {"परसों", 2}, {"परसो", 2}, {"नरसों", 3},
        {"நாளை மறுநாள்", 2}, {"நாளைமறுநாள்", 2}, {"நாளன்னைக்கு", 2},
        {"tomorrow", 1}, {"tmrw", 1}, {"tmr", 1}, {"kal", 1}, {"कल", 1}, {"நாளை", 1}, {"நாளைக்கு", 1},
        {"today", 0}, {"tonight", 0}, {"aaj", 0}, {"आज", 0}, {"இன்று", 0}, {"இன்னைக்கு", 0}
    };

    private static final Object[][] WEEKDAYS = {
        {"monday", DayOfWeek.MONDAY}, {"tuesday", DayOfWeek.TUESDAY}, {"wednesday", DayOfWeek.WEDNESDAY},
        {"thursday", DayOfWeek.THURSDAY}, {"friday", DayOfWeek.FRIDAY}, {"saturday", DayOfWeek.SATURDAY},
        {"sunday", DayOfWeek.SUNDAY},
        {"somvar", DayOfWeek.MONDAY}, {"mangalvar", DayOfWeek.TUESDAY}, {"budhvar", DayOfWeek.WEDNESDAY},
        {"guruvar", DayOfWeek.THURSDAY}, {"shukravar", DayOfWeek.FRIDAY}, {"shanivar", DayOfWeek.SATURDAY},
        {"ravivar", DayOfWeek.SUNDAY},
        {"सोमवार", DayOfWeek.MONDAY}, {"मंगलवार", DayOfWeek.TUESDAY}, {"बुधवार", DayOfWeek.WEDNESDAY},
        {"गुरुवार", DayOfWeek.THURSDAY}, {"शुक्रवार", DayOfWeek.FRIDAY}, {"शनिवार", DayOfWeek.SATURDAY},
        {"रविवार", DayOfWeek.SUNDAY},
        {"திங்கள்", DayOfWeek.MONDAY}, {"செவ்வாய்", DayOfWeek.TUESDAY}, {"புதன்", DayOfWeek.WEDNESDAY},
        {"வியாழன்", DayOfWeek.THURSDAY}, {"வெள்ளி", DayOfWeek.FRIDAY}, {"சனி", DayOfWeek.SATURDAY},
        {"ஞாயிறு", DayOfWeek.SUNDAY}
    };

    private static final Pattern IN_N_DAYS =
            Pattern.compile("(?:in|after)\\s+(\\d)\\s+days?|(\\d)\\s+din\\s+(?:baad|bad)|(\\d)\\s+दिन\\s+बाद");

    /**
     * Days from today the customer asked for (0 = today), or null if they named no day.
     * When several days are named ("not today, tomorrow") the last one wins.
     */
    public static Integer dayOffset(String text, LocalDate today) {
        String t = lower(text);
        boolean[] used = new boolean[t.length()];
        int bestPos = -1;
        Integer best = null;
        for (Object[] entry : DAY_WORDS) {
            String word = (String) entry[0];
            int from = 0;
            while (true) {
                int pos = t.indexOf(word, from);
                if (pos < 0) {
                    break;
                }
                from = pos + 1;
                if (isLatin(word) && !isWordAt(t, pos, word.length())) {
                    continue;
                }
                if (overlaps(used, pos, word.length())) {
                    continue;
                }
                mark(used, pos, word.length());
                if (pos > bestPos) {
                    bestPos = pos;
                    best = (Integer) entry[1];
                }
            }
        }
        for (Object[] entry : WEEKDAYS) {
            String word = (String) entry[0];
            int pos = t.lastIndexOf(word);
            if (pos >= 0 && (!isLatin(word) || isWordAt(t, pos, word.length())) && pos > bestPos) {
                DayOfWeek target = (DayOfWeek) entry[1];
                bestPos = pos;
                best = (target.getValue() - today.getDayOfWeek().getValue() + 7) % 7;
            }
        }
        Matcher m = IN_N_DAYS.matcher(t);
        while (m.find()) {
            if (m.start() > bestPos) {
                String digits = m.group(1) != null ? m.group(1) : (m.group(2) != null ? m.group(2) : m.group(3));
                bestPos = m.start();
                best = Integer.valueOf(digits);
            }
        }
        return best;
    }

    private static final Object[][] SLOT_WORDS = {
        {"morning", "morning"}, {"subah", "morning"}, {"subha", "morning"}, {"सुबह", "morning"}, {"காலை", "morning"},
        {"afternoon", "afternoon"}, {"noon", "afternoon"}, {"lunch", "afternoon"}, {"dopahar", "afternoon"},
        {"dophar", "afternoon"}, {"दोपहर", "afternoon"}, {"மதியம்", "afternoon"},
        {"evening", "evening"}, {"night", "evening"}, {"shaam", "evening"}, {"sham", "evening"},
        {"raat", "evening"}, {"शाम", "evening"}, {"रात", "evening"}, {"மாலை", "evening"}, {"இரவு", "evening"},
        {"சாயங்காலம்", "evening"}
    };

    private static final Pattern CLOCK_TIME =
            Pattern.compile("(?<!\\d)(\\d{1,2})(?::\\d{2})?\\s*(am|a\\.m\\.|pm|p\\.m\\.|baje|बजे|மணி)");

    /** morning, afternoon or evening, or null. The last mention wins. */
    public static String slot(String text) {
        String t = lower(text);
        int bestPos = -1;
        String best = null;
        for (Object[] entry : SLOT_WORDS) {
            String word = (String) entry[0];
            int pos = t.lastIndexOf(word);
            if (pos < 0) {
                continue;
            }
            if (isLatin(word) && !isWordAt(t, pos, word.length())) {
                // "afternoon" contains "noon": only count whole words.
                continue;
            }
            if (pos > bestPos) {
                bestPos = pos;
                best = (String) entry[1];
            }
        }
        Matcher m = CLOCK_TIME.matcher(t);
        while (m.find()) {
            if (m.start() <= bestPos) {
                continue;
            }
            int hour = Integer.parseInt(m.group(1));
            String unit = m.group(2);
            String fromClock;
            if (unit.startsWith("a")) {
                fromClock = "morning";
            } else if (unit.startsWith("p")) {
                fromClock = (hour == 12 || hour < 4) ? "afternoon" : "evening";
            } else {
                // "5 baje" has no am/pm: guess from usual delivery hours.
                if (hour >= 8 && hour <= 11) {
                    fromClock = "morning";
                } else if (hour == 12 || hour <= 3) {
                    fromClock = "afternoon";
                } else {
                    fromClock = "evening";
                }
            }
            bestPos = m.start();
            best = fromClock;
        }
        return best;
    }

    // ---------- address ----------

    /** Parts of an address found in one message. Any field may be null. */
    public static class AddressParts {
        public String line1;
        public String landmark;
        public String pincode;

        public boolean isEmpty() {
            return line1 == null && landmark == null && pincode == null;
        }
    }

    private static final String[] ADDRESS_WORDS = {
        "address", "pincode", "pin code", "landmark", "flat", "house", "plot", "street", "road", "sector",
        "colony", "nagar", "apartment", "floor", "pata", "ghar ka number",
        "पता", "पिनकोड", "पिन कोड", "मकान", "फ्लैट", "लैंडमार्क",
        "முகவரி", "பின்கோடு", "பின் கோடு", "வீடு", "தெரு"
    };
    private static final Pattern PINCODE_LABELLED = Pattern.compile(
            "(?:pincode|pin code|pin|zip|पिनकोड|पिन कोड|पिन|பின்கோடு|பின் கோடு)\\s*(?:no\\.?|is|hai|:|-)?\\s*(\\d{3,8})(?!\\d)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER = Pattern.compile("(?<![\\d-])(\\d{3,8})(?![\\d-])");
    private static final Pattern SIX_DIGITS = Pattern.compile("^[1-9]\\d{5}$");

    public static boolean isValidPincodeFormat(String pincode) {
        return pincode != null && SIX_DIGITS.matcher(pincode).matches();
    }

    /** Looks like the customer is giving an address (keywords, or several comma parts plus a pin). */
    public static boolean looksLikeAddress(String text) {
        String t = lower(text);
        if (containsWord(t, ADDRESS_WORDS) || containsAny(t, "पता", "पिनकोड", "முகவரி", "பின்கோடு")) {
            return true;
        }
        int commas = t.length() - t.replace(",", "").length();
        return commas >= 2 && findPincodeCandidate(t) != null;
    }

    /** The number most likely meant as a pincode: a labelled one, else the last 4-8 digit number. */
    public static String findPincodeCandidate(String text) {
        Matcher labelled = PINCODE_LABELLED.matcher(text);
        String found = null;
        while (labelled.find()) {
            found = labelled.group(1);
        }
        if (found != null) {
            return found;
        }
        Matcher m = NUMBER.matcher(text);
        String last = null;
        while (m.find()) {
            String n = m.group(1);
            if (n.length() >= 5) {
                last = n;
            }
        }
        return last;
    }

    private static final Pattern SENTENCE_BREAK = Pattern.compile("(?<=[.।:!?])\\s+");
    private static final Pattern LEAD_IN = Pattern.compile(
            "^(?:it is|it's|its|address is|my address is|new address is|correct address is|full address is|"
                    + "full address|address|naya address|sahi address|mera address)\\s*[:\\-]?\\s*",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LANDMARK_BEFORE = Pattern.compile(
            "^(?:near|landmark|opp\\.?|opposite|behind|next to|beside|close to)\\s+(.+)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern LANDMARK_AFTER = Pattern.compile(
            "^(.+?)\\s+(?:ke paas|ke pass|ke paas mein|ke saamne|ke samne|ke peeche|के पास|के सामने|के पीछे|"
                    + "அருகில்|பக்கத்தில்|எதிரில்|பின்னால்)$", Pattern.CASE_INSENSITIVE);

    /** Splits a free-text address into line1, landmark and pincode. */
    public static AddressParts extractAddress(String text, String city) {
        AddressParts parts = new AddressParts();
        String pin = findPincodeCandidate(text);

        // Drop lead-in sentences like "The address is wrong." and keep the part with the address.
        String[] sentences = SENTENCE_BREAK.split(text.trim());
        int start = sentences.length - 1;
        for (int i = 0; i < sentences.length; i++) {
            if (sentences[i].contains(",")) {
                start = i;
                break;
            }
        }
        StringBuilder body = new StringBuilder();
        for (int i = start; i < sentences.length; i++) {
            if (body.length() > 0) {
                body.append(' ');
            }
            body.append(sentences[i]);
        }
        String address = LEAD_IN.matcher(body.toString().trim()).replaceFirst("");

        List<String> line1Parts = new ArrayList<String>();
        for (String raw : address.split(",")) {
            String segment = raw.trim().replaceAll("[.।]+$", "").trim();
            if (segment.isEmpty()) {
                continue;
            }
            if (pin != null && segment.contains(pin)) {
                continue;
            }
            if (city != null && segment.equalsIgnoreCase(city)) {
                continue;
            }
            Matcher before = LANDMARK_BEFORE.matcher(segment);
            if (before.matches()) {
                parts.landmark = before.group(1).trim();
                continue;
            }
            Matcher after = LANDMARK_AFTER.matcher(segment);
            if (after.matches()) {
                parts.landmark = after.group(1).trim();
                continue;
            }
            line1Parts.add(segment);
        }
        if (!line1Parts.isEmpty() && hasDigitOrAddressWord(joinParts(line1Parts))) {
            parts.line1 = joinParts(line1Parts);
        }
        parts.pincode = pin;
        return parts;
    }

    /** Cleans a reply that is only a landmark ("near the SBI ATM") into "the SBI ATM". */
    public static String cleanLandmark(String text) {
        String t = text.trim().replaceAll("[.।]+$", "");
        Matcher before = LANDMARK_BEFORE.matcher(t);
        if (before.matches()) {
            return before.group(1).trim();
        }
        Matcher after = LANDMARK_AFTER.matcher(t);
        if (after.matches()) {
            return after.group(1).trim();
        }
        return t;
    }

    // ---------- helpers ----------

    private static boolean hasDigitOrAddressWord(String text) {
        return text.matches(".*\\d.*") || containsWord(lower(text), ADDRESS_WORDS);
    }

    private static String joinParts(List<String> parts) {
        StringBuilder out = new StringBuilder();
        for (String p : parts) {
            if (out.length() > 0) {
                out.append(", ");
            }
            out.append(p);
        }
        return out.toString();
    }

    static String lower(String text) {
        return text == null ? "" : text.toLowerCase(Locale.ROOT);
    }

    private static boolean containsAny(String text, String... needles) {
        for (String n : needles) {
            if (text.contains(n)) {
                return true;
            }
        }
        return false;
    }

    /** Whole-word match for Latin phrases ("han" must not match "hanuman"); plain contains for Indic. */
    private static boolean containsWord(String text, String[] words) {
        for (String w : words) {
            if (!isLatin(w)) {
                if (text.contains(w)) {
                    return true;
                }
                continue;
            }
            int from = 0;
            while (true) {
                int pos = text.indexOf(w, from);
                if (pos < 0) {
                    break;
                }
                if (isWordAt(text, pos, w.length())) {
                    return true;
                }
                from = pos + 1;
            }
        }
        return false;
    }

    /** Indic "no" words must stand alone ("ना" is inside many words). */
    private static boolean containsWordIndic(String text, String[] words) {
        String[] tokens = text.split("[\\s,.।!?]+");
        for (String token : tokens) {
            for (String w : words) {
                if (token.equals(w) || (w.length() > 2 && token.startsWith(w))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isLatin(String word) {
        for (int i = 0; i < word.length(); i++) {
            if (word.charAt(i) > 127) {
                return false;
            }
        }
        return true;
    }

    private static boolean isWordAt(String text, int pos, int length) {
        boolean leftOk = pos == 0 || !Character.isLetterOrDigit(text.charAt(pos - 1));
        int end = pos + length;
        boolean rightOk = end >= text.length() || !Character.isLetterOrDigit(text.charAt(end));
        return leftOk && rightOk;
    }

    private static boolean overlaps(boolean[] used, int pos, int length) {
        for (int i = pos; i < pos + length && i < used.length; i++) {
            if (used[i]) {
                return true;
            }
        }
        return false;
    }

    private static void mark(boolean[] used, int pos, int length) {
        for (int i = pos; i < pos + length && i < used.length; i++) {
            used[i] = true;
        }
    }
}
