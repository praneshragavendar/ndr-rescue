package com.pranesh.ndrrescue.brand;

import java.util.ArrayList;
import java.util.List;

/** Per-brand settings: tone, which fixes the bot may offer, and reply languages. */
public class BrandConfig {

    public String tone = "friendly";
    public List<String> allowedActions = new ArrayList<String>();
    public List<String> languages = new ArrayList<String>();

    public boolean allows(String action) {
        return allowedActions.isEmpty() || allowedActions.contains(action);
    }

    /** Reply in the customer's language if the brand supports it, else the brand's first language. */
    public String replyLanguage(String customerLanguage) {
        if (languages.isEmpty() || languages.contains(customerLanguage)) {
            return customerLanguage;
        }
        return languages.get(0);
    }
}
