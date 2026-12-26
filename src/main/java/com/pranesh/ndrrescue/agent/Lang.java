package com.pranesh.ndrrescue.agent;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** The four reply languages: English, Hinglish (Roman script), Hindi (Devanagari), Tamil. */
public final class Lang {

    public static final String EN = "en";
    public static final String HINGLISH = "hinglish";
    public static final String HI = "hi";
    public static final String TA = "ta";

    /** Common Hindi words written in Roman script that are not also English words. */
    private static final Set<String> HINGLISH_WORDS = new HashSet<String>(Arrays.asList(
            "hai", "hain", "nahi", "nahin", "haan", "han", "kal", "parso", "parson", "narso", "subah",
            "shaam", "sham", "dopahar", "karo", "kar", "kya", "mein", "bhej", "bhejo", "bhejna", "bhaiya",
            "bhai", "chahiye", "theek", "thik", "galat", "ghar", "abhi", "aap", "aapka", "mera", "meri", "mat",
            "wapas", "jao", "tha", "thi", "toh", "kyun", "batao", "accha", "acha", "sakta", "sakti", "lunga",
            "pehle", "phir", "kaun", "jeeta", "dimaag", "pagal", "bekaar", "bekar", "baar", "ko", "ka", "ke",
            "ki", "ho", "hoon", "hu", "karta", "kijiye", "dijiye", "sahi", "aaj", "paas", "ji", "nai", "kab",
            "aana", "aa", "lena", "dena", "kahan", "kuch", "kaise", "bilkul", "zaroor", "jaldi"));

    private Lang() {
    }

    /**
     * Guesses the language of a message. Messages that carry no signal ("ok", "STOP", "411021")
     * keep the previous language.
     */
    public static String detect(String text, String previous) {
        if (text == null) {
            return previous;
        }
        int tamil = 0;
        int devanagari = 0;
        int latin = 0;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '\u0B80' && ch <= '\u0BFF') {
                tamil++;
            } else if (ch >= '\u0900' && ch <= '\u097F') {
                devanagari++;
            } else if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) {
                latin++;
            }
        }
        if (tamil > 0 && tamil >= devanagari) {
            return TA;
        }
        if (devanagari > 0) {
            return HI;
        }
        if (latin == 0) {
            return previous;
        }
        String[] words = text.toLowerCase(Locale.ROOT).split("[^a-z]+");
        int hinglishHits = 0;
        int wordCount = 0;
        for (String word : words) {
            if (word.isEmpty()) {
                continue;
            }
            wordCount++;
            if (HINGLISH_WORDS.contains(word)) {
                hinglishHits++;
            }
        }
        if (hinglishHits > 0) {
            return HINGLISH;
        }
        // A lone "ok"/"stop"/"yes" tells us little; keep Hindi or Tamil if that is what they wrote before.
        if (wordCount <= 1 && previous != null) {
            return previous;
        }
        return EN;
    }

    public static int index(String lang) {
        if (HINGLISH.equals(lang)) {
            return 1;
        }
        if (HI.equals(lang)) {
            return 2;
        }
        if (TA.equals(lang)) {
            return 3;
        }
        return 0;
    }
}
