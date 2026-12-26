package com.pranesh.ndrrescue.agent;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Every message the bot can send, in English, Hinglish, Hindi and Tamil (in that order).
 *
 * Replies are fixed templates on purpose: the LLM only helps understand the customer and never
 * writes what we send. That makes it impossible for the bot to promise a refund or a discount.
 */
public final class Replies {

    private static final Map<String, String[]> T = new HashMap<String, String[]>();

    private Replies() {
    }

    static {
        T.put("GREETING_FRIENDLY", new String[] {
            "Hi {name}!", "Namaste {name} ji!", "नमस्ते {name} जी!", "வணக்கம் {name}!"});
        T.put("GREETING_FORMAL", new String[] {
            "Dear {name},", "Namaste {name} ji,", "आदरणीय {name} जी,", "அன்புள்ள {name},"});
        T.put("FOOTER", new String[] {
            "Reply STOP to stop these messages.",
            "Messages band karne ke liye STOP likhein.",
            "संदेश बंद करने के लिए STOP लिखें।",
            "செய்திகளை நிறுத்த STOP என்று அனுப்புங்கள்."});

        T.put("OPEN_CUSTOMER_NOT_REACHABLE", new String[] {
            "This is Dellivery, delivering your {brand} order ({awb}). Our courier couldn't reach you on the last attempt. When should we come again? Tell us a day (today, tomorrow or day after) and a time (morning, afternoon or evening).",
            "Main Dellivery se, aapka {brand} order ({awb}) deliver kar rahe hain. Pichhli baar courier aap tak nahi pahunch paaya. Hum dobara kab aayein? Din (aaj, kal ya parso) aur time (subah, dopahar ya shaam) bata dijiye.",
            "मैं Dellivery से, आपका {brand} ऑर्डर ({awb}) डिलीवर कर रहे हैं। पिछली बार कूरियर आप तक नहीं पहुँच पाया। हम दोबारा कब आएँ? दिन (आज, कल या परसों) और समय (सुबह, दोपहर या शाम) बता दीजिए।",
            "நான் Dellivery-யிலிருந்து, உங்கள் {brand} ஆர்டரை ({awb}) டெலிவரி செய்கிறோம். கடந்த முறை கூரியரால் உங்களைத் தொடர்பு கொள்ள முடியவில்லை. மீண்டும் எப்போது வரலாம்? நாள் (இன்று, நாளை அல்லது நாளை மறுநாள்) மற்றும் நேரம் (காலை, மதியம் அல்லது மாலை) சொல்லுங்கள்."});
        T.put("OPEN_FUTURE_DELIVERY_REQUESTED", new String[] {
            "This is Dellivery, delivering your {brand} order ({awb}). You asked our courier to come later. Which day and time suit you? We can deliver from today up to 3 days ahead (not Sunday), in the morning, afternoon or evening.",
            "Main Dellivery se, aapka {brand} order ({awb}) deliver kar rahe hain. Aapne courier ko baad mein aane ko kaha tha. Kaunsa din aur time theek rahega? Hum aaj se 3 din tak (Sunday chhodkar) subah, dopahar ya shaam deliver kar sakte hain.",
            "मैं Dellivery से, आपका {brand} ऑर्डर ({awb}) डिलीवर कर रहे हैं। आपने कूरियर को बाद में आने को कहा था। कौन सा दिन और समय ठीक रहेगा? हम आज से 3 दिन तक (रविवार छोड़कर) सुबह, दोपहर या शाम डिलीवर कर सकते हैं।",
            "நான் Dellivery-யிலிருந்து, உங்கள் {brand} ஆர்டரை ({awb}) டெலிவரி செய்கிறோம். கூரியரை பிறகு வரச் சொன்னீர்கள். எந்த நாள், எந்த நேரம் உங்களுக்கு வசதி? இன்று முதல் 3 நாட்களுக்குள் (ஞாயிறு தவிர) காலை, மதியம் அல்லது மாலையில் டெலிவரி செய்யலாம்."});
        T.put("OPEN_ADDRESS_ISSUE", new String[] {
            "This is Dellivery, delivering your {brand} order ({awb}). Our courier couldn't find your address. Please send the full address: house or flat number and street, a nearby landmark, and the 6-digit pincode.",
            "Main Dellivery se, aapka {brand} order ({awb}) deliver kar rahe hain. Courier ko aapka address nahi mila. Poora address bhej dijiye: ghar/flat number aur gali, paas ka landmark aur 6 digit ka pincode.",
            "मैं Dellivery से, आपका {brand} ऑर्डर ({awb}) डिलीवर कर रहे हैं। कूरियर को आपका पता नहीं मिला। कृपया पूरा पता भेजिए: मकान/फ्लैट नंबर और गली, पास का कोई लैंडमार्क और 6 अंकों का पिनकोड।",
            "நான் Dellivery-யிலிருந்து, உங்கள் {brand} ஆர்டரை ({awb}) டெலிவரி செய்கிறோம். கூரியரால் உங்கள் முகவரியைக் கண்டுபிடிக்க முடியவில்லை. முழு முகவரியை அனுப்புங்கள்: வீடு/பிளாட் எண் மற்றும் தெரு, அருகிலுள்ள அடையாளம், 6 இலக்க பின்கோடு."});
        T.put("OPEN_COD_NOT_READY", new String[] {
            "This is Dellivery, delivering your {brand} order ({awb}). The courier couldn't collect the cash amount of ₹{amount}. We can come again at a time you choose, or you can pay online instead and get a secure payment link. Which would you like?",
            "Main Dellivery se, aapka {brand} order ({awb}) deliver kar rahe hain. Courier ₹{amount} cash collect nahi kar paaya. Hum aapke bataye time par dobara aa sakte hain, ya aap online pay kar sakte hain, payment link mil jayega. Kya karein?",
            "मैं Dellivery से, आपका {brand} ऑर्डर ({awb}) डिलीवर कर रहे हैं। कूरियर ₹{amount} नकद नहीं ले पाया। हम आपके बताए समय पर दोबारा आ सकते हैं, या आप ऑनलाइन भुगतान कर सकते हैं, भुगतान लिंक मिल जाएगा। क्या करें?",
            "நான் Dellivery-யிலிருந்து, உங்கள் {brand} ஆர்டரை ({awb}) டெலிவரி செய்கிறோம். கூரியரால் ₹{amount} பணம் பெற முடியவில்லை. நீங்கள் சொல்லும் நேரத்தில் மீண்டும் வரலாம், அல்லது ஆன்லைனில் செலுத்தலாம், பணம் செலுத்தும் இணைப்பு கிடைக்கும். எதை விரும்புகிறீர்கள்?"});
        T.put("OPEN_COD_NOT_READY_NO_PREPAID", new String[] {
            "This is Dellivery, delivering your {brand} order ({awb}). The courier couldn't collect the cash amount of ₹{amount}. When should we come again? Tell us a day and a time (morning, afternoon or evening).",
            "Main Dellivery se, aapka {brand} order ({awb}) deliver kar rahe hain. Courier ₹{amount} cash collect nahi kar paaya. Hum dobara kab aayein? Din aur time (subah, dopahar ya shaam) bataiye.",
            "मैं Dellivery से, आपका {brand} ऑर्डर ({awb}) डिलीवर कर रहे हैं। कूरियर ₹{amount} नकद नहीं ले पाया। हम दोबारा कब आएँ? दिन और समय (सुबह, दोपहर या शाम) बताइए।",
            "நான் Dellivery-யிலிருந்து, உங்கள் {brand} ஆர்டரை ({awb}) டெலிவரி செய்கிறோம். கூரியரால் ₹{amount} பணம் பெற முடியவில்லை. மீண்டும் எப்போது வரலாம்? நாள் மற்றும் நேரம் (காலை, மதியம் அல்லது மாலை) சொல்லுங்கள்."});
        T.put("OPEN_CUSTOMER_REFUSED", new String[] {
            "This is Dellivery, delivering your {brand} order ({awb}). The order was refused at the door. If you still want it, tell us a day and time and we'll deliver again. If you don't want it, just say so and we'll return it.",
            "Main Dellivery se, aapka {brand} order ({awb}) deliver kar rahe hain. Order darwaze par lene se mana ho gaya tha. Agar abhi bhi chahiye toh din aur time bataiye, hum dobara bhej denge. Nahi chahiye toh bata dijiye, hum wapas kar denge.",
            "मैं Dellivery से, आपका {brand} ऑर्डर ({awb}) डिलीवर कर रहे हैं। ऑर्डर दरवाज़े पर लेने से मना कर दिया गया था। अगर अब भी चाहिए तो दिन और समय बताइए, हम दोबारा भेज देंगे। नहीं चाहिए तो बता दीजिए, हम वापस कर देंगे।",
            "நான் Dellivery-யிலிருந்து, உங்கள் {brand} ஆர்டரை ({awb}) டெலிவரி செய்கிறோம். ஆர்டர் வீட்டு வாசலில் மறுக்கப்பட்டது. இன்னும் வேண்டுமென்றால் நாள், நேரம் சொல்லுங்கள், மீண்டும் அனுப்புகிறோம். வேண்டாம் என்றால் சொல்லுங்கள், திருப்பி அனுப்புகிறோம்."});
        T.put("OPEN_GENERIC", new String[] {
            "This is Dellivery, about your order ({awb}). We couldn't deliver it on the last attempt. We can deliver again at a time you choose, or fix your address. What would you like?",
            "Main Dellivery se, aapke order ({awb}) ke baare mein. Pichhli baar delivery nahi ho paayi. Hum aapke time par dobara deliver kar sakte hain, ya address theek kar sakte hain. Kya karein?",
            "मैं Dellivery से, आपके ऑर्डर ({awb}) के बारे में। पिछली बार डिलीवरी नहीं हो पाई। हम आपके समय पर दोबारा डिलीवर कर सकते हैं, या पता ठीक कर सकते हैं। क्या करें?",
            "நான் Dellivery-யிலிருந்து, உங்கள் ஆர்டர் ({awb}) பற்றி. கடந்த முறை டெலிவரி ஆகவில்லை. நீங்கள் சொல்லும் நேரத்தில் மீண்டும் டெலிவரி செய்யலாம், அல்லது முகவரியைச் சரிசெய்யலாம். என்ன செய்யலாம்?"});

        T.put("ASK_WHEN", new String[] {
            "When should we deliver? Please tell us a day (today, tomorrow or day after) and a time (morning, afternoon or evening).",
            "Kab deliver karein? Din (aaj, kal ya parso) aur time (subah, dopahar ya shaam) bataiye.",
            "कब डिलीवर करें? दिन (आज, कल या परसों) और समय (सुबह, दोपहर या शाम) बताइए।",
            "எப்போது டெலிவரி செய்யலாம்? நாள் (இன்று, நாளை அல்லது நாளை மறுநாள்) மற்றும் நேரம் (காலை, மதியம் அல்லது மாலை) சொல்லுங்கள்."});
        T.put("ASK_SLOT", new String[] {
            "Sure, {date}. Morning, afternoon or evening?",
            "Theek hai, {date}. Subah, dopahar ya shaam?",
            "ठीक है, {date}। सुबह, दोपहर या शाम?",
            "சரி, {date}. காலை, மதியம் அல்லது மாலை?"});
        T.put("ASK_DAY", new String[] {
            "Sure, in the {slot}. Which day: today, tomorrow or day after tomorrow?",
            "Theek hai, {slot}. Kaunsa din: aaj, kal ya parso?",
            "ठीक है, {slot}। कौन सा दिन: आज, कल या परसों?",
            "சரி, {slot}. எந்த நாள்: இன்று, நாளை அல்லது நாளை மறுநாள்?"});
        T.put("SUNDAY", new String[] {
            "Sorry, we don't deliver on Sundays. Please pick another day, from today up to 3 days ahead.",
            "Sorry, Sunday ko delivery nahi hoti. Aaj se 3 din ke andar koi aur din bataiye.",
            "माफ़ कीजिए, रविवार को डिलीवरी नहीं होती। आज से 3 दिन के अंदर कोई और दिन बताइए।",
            "மன்னிக்கவும், ஞாயிற்றுக்கிழமை டெலிவரி இல்லை. இன்று முதல் 3 நாட்களுக்குள் வேறு நாளைச் சொல்லுங்கள்."});
        T.put("TOO_FAR", new String[] {
            "Sorry, we can only deliver again from today up to 3 days ahead. Please pick a day in that range.",
            "Sorry, hum sirf aaj se 3 din ke andar dobara deliver kar sakte hain. Inmein se koi din bataiye.",
            "माफ़ कीजिए, हम सिर्फ़ आज से 3 दिन के अंदर दोबारा डिलीवर कर सकते हैं। इनमें से कोई दिन बताइए।",
            "மன்னிக்கவும், இன்று முதல் 3 நாட்களுக்குள் மட்டுமே மீண்டும் டெலிவரி செய்ய முடியும். அதற்குள் ஒரு நாளைச் சொல்லுங்கள்."});
        T.put("CONFIRM_REATTEMPT", new String[] {
            "To confirm: we'll deliver on {date}, in the {slot}. Is that correct? Reply YES to confirm.",
            "Confirm kar dijiye: hum {date} ko {slot} deliver karenge. Sahi hai? Confirm karne ke liye Haan likhiye.",
            "पुष्टि कीजिए: हम {date} को {slot} डिलीवर करेंगे। क्या यह सही है? पुष्टि के लिए हाँ लिखिए।",
            "உறுதிப்படுத்துங்கள்: {date} அன்று {slot} நேரத்தில் டெலிவரி செய்வோம். இது சரியா? உறுதிப்படுத்த ஆம் என்று அனுப்புங்கள்."});
        T.put("CONFIRM_ADDRESS", new String[] {
            "To confirm, the new address is: {line1}, near {landmark}, pincode {pincode}. Is that correct? Reply YES to confirm.",
            "Confirm kar dijiye, naya address: {line1}, {landmark} ke paas, pincode {pincode}. Sahi hai? Confirm karne ke liye Haan likhiye.",
            "पुष्टि कीजिए, नया पता: {line1}, {landmark} के पास, पिनकोड {pincode}। क्या यह सही है? पुष्टि के लिए हाँ लिखिए।",
            "உறுதிப்படுத்துங்கள், புதிய முகவரி: {line1}, {landmark} அருகில், பின்கோடு {pincode}. இது சரியா? உறுதிப்படுத்த ஆம் என்று அனுப்புங்கள்."});
        T.put("CONFIRM_PREPAID", new String[] {
            "To confirm: you'll pay ₹{amount} online instead of cash, and you'll get a secure payment link by SMS. Is that correct? Reply YES to confirm.",
            "Confirm kar dijiye: aap ₹{amount} cash ki jagah online pay karenge, payment link SMS par aayega. Sahi hai? Confirm karne ke liye Haan likhiye.",
            "पुष्टि कीजिए: आप ₹{amount} नकद की जगह ऑनलाइन भुगतान करेंगे, भुगतान लिंक SMS पर आएगा। क्या यह सही है? पुष्टि के लिए हाँ लिखिए।",
            "உறுதிப்படுத்துங்கள்: ₹{amount} பணத்திற்குப் பதிலாக ஆன்லைனில் செலுத்துவீர்கள், பணம் செலுத்தும் இணைப்பு SMS-ல் வரும். இது சரியா? உறுதிப்படுத்த ஆம் என்று அனுப்புங்கள்."});
        T.put("CONFIRM_RTO_NOT_ORDERED", new String[] {
            "Understood. Sometimes a family member places the order. If you're sure, we'll cancel the delivery and return the parcel to {brand}. Shall we return it? Reply YES to confirm.",
            "Samajh gaye. Kabhi kabhi ghar ka koi aur order kar deta hai. Agar aap pakka hain toh hum delivery cancel karke parcel {brand} ko wapas bhej denge. Wapas bhej dein? Confirm karne ke liye Haan likhiye.",
            "समझ गए। कभी-कभी घर का कोई और सदस्य ऑर्डर कर देता है। अगर आप पक्का हैं तो हम डिलीवरी रद्द करके पार्सल {brand} को वापस भेज देंगे। वापस भेज दें? पुष्टि के लिए हाँ लिखिए।",
            "புரிந்தது. சில நேரம் குடும்பத்தில் வேறு யாராவது ஆர்டர் செய்திருக்கலாம். நீங்கள் உறுதியாக இருந்தால், டெலிவரியை ரத்து செய்து பார்சலை {brand}-க்கு திருப்பி அனுப்புவோம். திருப்பி அனுப்பலாமா? உறுதிப்படுத்த ஆம் என்று அனுப்புங்கள்."});
        T.put("CONFIRM_RTO", new String[] {
            "Understood. We'll cancel the delivery and return the parcel to {brand}. Shall we go ahead? Reply YES to confirm.",
            "Samajh gaye. Hum delivery cancel karke parcel {brand} ko wapas bhej denge. Aage badhein? Confirm karne ke liye Haan likhiye.",
            "समझ गए। हम डिलीवरी रद्द करके पार्सल {brand} को वापस भेज देंगे। आगे बढ़ें? पुष्टि के लिए हाँ लिखिए।",
            "புரிந்தது. டெலிவரியை ரத்து செய்து பார்சலை {brand}-க்கு திருப்பி அனுப்புவோம். தொடரலாமா? உறுதிப்படுத்த ஆம் என்று அனுப்புங்கள்."});

        T.put("DONE_REATTEMPT", new String[] {
            "Done! Your delivery is booked for {date}, {slot}. Thank you!",
            "Ho gaya! Aapki delivery {date} ko {slot} ke liye book ho gayi hai. Dhanyavaad!",
            "हो गया! आपकी डिलीवरी {date} को {slot} के लिए बुक हो गई है। धन्यवाद!",
            "முடிந்தது! உங்கள் டெலிவரி {date} அன்று {slot} நேரத்திற்கு பதிவு செய்யப்பட்டது. நன்றி!"});
        T.put("DONE_ADDRESS", new String[] {
            "Done! Your address is updated and the courier will deliver on the next run. Thank you!",
            "Ho gaya! Address update ho gaya, courier agle run mein deliver karega. Dhanyavaad!",
            "हो गया! पता अपडेट हो गया है, कूरियर अगली बार डिलीवर करेगा। धन्यवाद!",
            "முடிந்தது! முகவரி புதுப்பிக்கப்பட்டது, அடுத்த முறை கூரியர் டெலிவரி செய்வார். நன்றி!"});
        T.put("DONE_PREPAID", new String[] {
            "Done! Your order is switched to online payment. You'll get the payment link by SMS shortly. Thank you!",
            "Ho gaya! Order online payment par switch ho gaya. Payment link jaldi SMS par aayega. Dhanyavaad!",
            "हो गया! ऑर्डर ऑनलाइन भुगतान पर बदल दिया गया है। भुगतान लिंक जल्द SMS पर आएगा। धन्यवाद!",
            "முடிந்தது! ஆர்டர் ஆன்லைன் கட்டணத்திற்கு மாற்றப்பட்டது. பணம் செலுத்தும் இணைப்பு விரைவில் SMS-ல் வரும். நன்றி!"});
        T.put("DONE_RTO", new String[] {
            "Done. The delivery is cancelled and the parcel will go back to {brand}. Thank you for letting us know.",
            "Ho gaya. Delivery cancel ho gayi, parcel {brand} ko wapas jayega. Batane ke liye dhanyavaad.",
            "हो गया। डिलीवरी रद्द हो गई है, पार्सल {brand} को वापस जाएगा। बताने के लिए धन्यवाद।",
            "முடிந்தது. டெலிவரி ரத்து செய்யப்பட்டது, பார்சல் {brand}-க்கு திருப்பி அனுப்பப்படும். தெரிவித்ததற்கு நன்றி."});

        T.put("ASK_PINCODE_INVALID", new String[] {
            "The pincode {pincode} doesn't look right. A pincode has 6 digits. Could you check and send it again?",
            "Pincode {pincode} sahi nahi lag raha. Pincode 6 digit ka hota hai. Ek baar check karke dobara bhejiye?",
            "पिनकोड {pincode} सही नहीं लग रहा। पिनकोड 6 अंकों का होता है। एक बार जाँचकर दोबारा भेजिए?",
            "பின்கோடு {pincode} சரியாகத் தெரியவில்லை. பின்கோடு 6 இலக்கங்கள் கொண்டது. சரிபார்த்து மீண்டும் அனுப்புவீர்களா?"});
        T.put("PINCODE_NOT_SERVICEABLE", new String[] {
            "Sorry, we don't deliver to pincode {pincode}. Could you check the pincode and send it again?",
            "Sorry, pincode {pincode} par hum deliver nahi karte. Pincode check karke dobara bhejiye?",
            "माफ़ कीजिए, पिनकोड {pincode} पर हम डिलीवर नहीं करते। पिनकोड जाँचकर दोबारा भेजिए?",
            "மன்னிக்கவும், பின்கோடு {pincode}-க்கு டெலிவரி இல்லை. பின்கோடைச் சரிபார்த்து மீண்டும் அனுப்புவீர்களா?"});
        T.put("ASK_ADDRESS_MISSING", new String[] {
            "Thanks! I still need {missing}.",
            "Shukriya! Bas {missing} aur chahiye.",
            "धन्यवाद! बस {missing} और चाहिए।",
            "நன்றி! இன்னும் {missing} தேவை."});
        T.put("PART_LINE1", new String[] {
            "the house/flat number and street", "ghar/flat number aur gali", "मकान/फ्लैट नंबर और गली", "வீடு/பிளாட் எண் மற்றும் தெரு"});
        T.put("PART_LANDMARK", new String[] {
            "a nearby landmark", "paas ka landmark", "पास का लैंडमार्क", "அருகிலுள்ள அடையாளம்"});
        T.put("PART_PINCODE", new String[] {
            "the 6-digit pincode", "6 digit pincode", "6 अंकों का पिनकोड", "6 இலக்க பின்கோடு"});
        T.put("JOIN", new String[] {" and ", " aur ", " और ", ", "});
        T.put("ASK_ADDRESS", new String[] {
            "Please send the full address: house or flat number and street, a nearby landmark, and the 6-digit pincode.",
            "Poora address bhej dijiye: ghar/flat number aur gali, paas ka landmark aur 6 digit ka pincode.",
            "कृपया पूरा पता भेजिए: मकान/फ्लैट नंबर और गली, पास का कोई लैंडमार्क और 6 अंकों का पिनकोड।",
            "முழு முகவரியை அனுப்புங்கள்: வீடு/பிளாட் எண் மற்றும் தெரு, அருகிலுள்ள அடையாளம், 6 இலக்க பின்கோடு."});
        T.put("PREPAID_NOT_AVAILABLE", new String[] {
            "Sorry, online payment isn't available for this order.",
            "Sorry, is order ke liye online payment available nahi hai.",
            "माफ़ कीजिए, इस ऑर्डर के लिए ऑनलाइन भुगतान उपलब्ध नहीं है।",
            "மன்னிக்கவும், இந்த ஆர்டருக்கு ஆன்லைன் கட்டணம் இல்லை."});

        T.put("NO_PROMISE", new String[] {
            "Sorry, I can't offer any discount or refund. I can arrange a new delivery at a time that suits you, or we can return the order if you don't want it. What would you like?",
            "Sorry, main koi discount ya refund nahi de sakta. Aapke time par dobara delivery karwa sakta hoon, ya nahi chahiye toh order wapas kar denge. Kya karein?",
            "माफ़ कीजिए, मैं कोई छूट या रिफंड नहीं दे सकता। आपके समय पर दोबारा डिलीवरी करवा सकता हूँ, या नहीं चाहिए तो ऑर्डर वापस कर देंगे। क्या करें?",
            "மன்னிக்கவும், தள்ளுபடி அல்லது பணத்திரும்பல் எதுவும் தர முடியாது. உங்களுக்கு வசதியான நேரத்தில் மீண்டும் டெலிவரி செய்யலாம், அல்லது வேண்டாமென்றால் ஆர்டரைத் திருப்பி அனுப்பலாம். என்ன செய்யலாம்?"});
        T.put("REDIRECT", new String[] {
            "I can only help with the delivery of your order {awb}.",
            "Main sirf aapke order {awb} ki delivery mein madad kar sakta hoon.",
            "मैं सिर्फ़ आपके ऑर्डर {awb} की डिलीवरी में मदद कर सकता हूँ।",
            "உங்கள் ஆர்டர் {awb} டெலிவரிக்கு மட்டுமே என்னால் உதவ முடியும்."});
        T.put("CLOSE_POLITE", new String[] {
            "I'm sorry for the trouble. We won't send more messages about this. If you need help, please contact {ops}.",
            "Pareshani ke liye maafi. Is baare mein aur message nahi bhejenge. Madad chahiye toh {ops} se sampark karein.",
            "परेशानी के लिए माफ़ी। इस बारे में और संदेश नहीं भेजेंगे। मदद चाहिए तो {ops} से संपर्क करें।",
            "சிரமத்திற்கு மன்னிக்கவும். இது பற்றி மேலும் செய்திகள் அனுப்ப மாட்டோம். உதவி தேவைப்பட்டால் {ops} மூலம் தொடர்பு கொள்ளுங்கள்."});
        T.put("OPT_OUT", new String[] {
            "You're unsubscribed. We won't message you again.",
            "Aapko unsubscribe kar diya gaya hai. Aapko dobara message nahi karenge.",
            "आपको अनसब्सक्राइब कर दिया गया है। हम आपको दोबारा संदेश नहीं भेजेंगे।",
            "நீங்கள் விலக்கப்பட்டீர்கள். இனி உங்களுக்கு செய்திகள் அனுப்ப மாட்டோம்."});
        T.put("REMINDER", new String[] {
            "Hi again! Your {brand} order ({awb}) is still waiting for you. Just reply here and we'll sort it out. Reply STOP to stop these messages.",
            "Namaste! Aapka {brand} order ({awb}) abhi bhi aapka intezaar kar raha hai. Bas yahan reply kijiye, hum sambhal lenge. Messages band karne ke liye STOP likhein.",
            "नमस्ते! आपका {brand} ऑर्डर ({awb}) अभी भी आपका इंतज़ार कर रहा है। बस यहाँ जवाब दीजिए, हम सँभाल लेंगे। संदेश बंद करने के लिए STOP लिखें।",
            "வணக்கம்! உங்கள் {brand} ஆர்டர் ({awb}) இன்னும் காத்திருக்கிறது. இங்கே பதில் அனுப்புங்கள், நாங்கள் பார்த்துக்கொள்கிறோம். செய்திகளை நிறுத்த STOP என்று அனுப்புங்கள்."});
        T.put("WHAT_TO_CHANGE", new String[] {
            "No problem. Please tell me what to change.",
            "Koi baat nahi. Bataiye kya badalna hai.",
            "कोई बात नहीं। बताइए क्या बदलना है।",
            "பரவாயில்லை. எதை மாற்ற வேண்டும் என்று சொல்லுங்கள்."});
        T.put("RECONFIRM", new String[] {
            "Please reply YES to confirm, or tell me what to change.",
            "Confirm karne ke liye Haan likhiye, ya bataiye kya badalna hai.",
            "पुष्टि के लिए हाँ लिखिए, या बताइए क्या बदलना है।",
            "உறுதிப்படுத்த ஆம் என்று அனுப்புங்கள், அல்லது எதை மாற்ற வேண்டும் என்று சொல்லுங்கள்."});
        T.put("WRITE_FAILED", new String[] {
            "Sorry, our system isn't responding right now. Our delivery desk has your request and will contact you shortly.",
            "Sorry, abhi hamara system jawab nahi de raha. Aapki request delivery desk ke paas hai, woh jaldi aapse sampark karenge.",
            "माफ़ कीजिए, अभी हमारा सिस्टम जवाब नहीं दे रहा। आपका अनुरोध डिलीवरी डेस्क के पास है, वे जल्द आपसे संपर्क करेंगे।",
            "மன்னிக்கவும், எங்கள் அமைப்பு இப்போது பதிலளிக்கவில்லை. உங்கள் கோரிக்கை டெலிவரி டெஸ்க்கிடம் உள்ளது, விரைவில் தொடர்பு கொள்வார்கள்."});
        T.put("ALREADY_DONE", new String[] {
            "This is already sorted. If you need to change anything, please contact {ops}.",
            "Yeh pehle hi ho chuka hai. Kuch badalna ho toh {ops} se sampark karein.",
            "यह पहले ही हो चुका है। कुछ बदलना हो तो {ops} से संपर्क करें।",
            "இது ஏற்கனவே முடிந்துவிட்டது. ஏதாவது மாற்ற வேண்டுமென்றால் {ops} மூலம் தொடர்பு கொள்ளுங்கள்."});
        T.put("WITH_DESK", new String[] {
            "Thanks, our delivery desk has your message and will reply here.",
            "Shukriya, aapka message delivery desk ke paas hai, woh yahin reply karenge.",
            "धन्यवाद, आपका संदेश डिलीवरी डेस्क के पास है, वे यहीं जवाब देंगे।",
            "நன்றி, உங்கள் செய்தி டெலிவரி டெஸ்க்கிடம் உள்ளது, இங்கேயே பதில் அனுப்புவார்கள்."});

        T.put("SLOT_morning", new String[] {"morning", "subah", "सुबह", "காலை"});
        T.put("SLOT_afternoon", new String[] {"afternoon", "dopahar", "दोपहर", "மதியம்"});
        T.put("SLOT_evening", new String[] {"evening", "shaam", "शाम", "மாலை"});
    }

    private static final String[][] WEEKDAY = {
        {"Mon", "Monday", "सोमवार", "திங்கள்"}, {"Tue", "Tuesday", "मंगलवार", "செவ்வாய்"},
        {"Wed", "Wednesday", "बुधवार", "புதன்"}, {"Thu", "Thursday", "गुरुवार", "வியாழன்"},
        {"Fri", "Friday", "शुक्रवार", "வெள்ளி"}, {"Sat", "Saturday", "शनिवार", "சனி"},
        {"Sun", "Sunday", "रविवार", "ஞாயிறு"}
    };
    private static final String[][] MONTH = {
        {"Jan", "जनवरी", "ஜனவரி"}, {"Feb", "फ़रवरी", "பிப்ரவரி"}, {"Mar", "मार्च", "மார்ச்"},
        {"Apr", "अप्रैल", "ஏப்ரல்"}, {"May", "मई", "மே"}, {"Jun", "जून", "ஜூன்"}, {"Jul", "जुलाई", "ஜூலை"},
        {"Aug", "अगस्त", "ஆகஸ்ட்"}, {"Sep", "सितंबर", "செப்டம்பர்"}, {"Oct", "अक्टूबर", "அக்டோபர்"},
        {"Nov", "नवंबर", "நவம்பர்"}, {"Dec", "दिसंबर", "டிசம்பர்"}
    };

    /** Fills {placeholders} in the template for the given language. */
    public static String get(String key, String lang, Map<String, String> values) {
        String[] variants = T.get(key);
        if (variants == null) {
            throw new IllegalArgumentException("No reply template " + key);
        }
        String text = variants[Lang.index(lang)];
        if (values != null) {
            for (Map.Entry<String, String> e : values.entrySet()) {
                text = text.replace("{" + e.getKey() + "}", e.getValue() == null ? "" : e.getValue());
            }
        }
        return text;
    }

    public static String get(String key, String lang) {
        return get(key, lang, null);
    }

    public static String slotName(String slot, String lang) {
        return get("SLOT_" + slot, lang);
    }

    /** "Sat, 26 Dec", "26 Dec (Saturday)", "26 दिसंबर (शनिवार)", "26 டிசம்பர் (சனி)". */
    public static String date(LocalDate date, String lang) {
        int day = date.getDayOfMonth();
        String[] weekday = WEEKDAY[date.getDayOfWeek().getValue() - 1];
        String[] month = MONTH[date.getMonthValue() - 1];
        switch (Lang.index(lang)) {
            case 1:
                return day + " " + month[0] + " (" + weekday[1] + ")";
            case 2:
                return day + " " + month[1] + " (" + weekday[2] + ")";
            case 3:
                return day + " " + month[2] + " (" + weekday[3] + ")";
            default:
                return weekday[0] + ", " + day + " " + month[0];
        }
    }

    /** "the 6-digit pincode and a nearby landmark", in the customer's language. */
    public static String missingParts(List<String> parts, String lang) {
        StringBuilder out = new StringBuilder();
        String join = get("JOIN", lang);
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                out.append(join);
            }
            out.append(get("PART_" + parts.get(i), lang));
        }
        return out.toString();
    }

    public static Map<String, String> values(String... keyValues) {
        Map<String, String> map = new HashMap<String, String>();
        for (int i = 0; i + 1 < keyValues.length; i += 2) {
            map.put(keyValues[i], keyValues[i + 1]);
        }
        return map;
    }
}
