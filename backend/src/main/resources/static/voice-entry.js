/* Voice entry: turns a spoken (or typed) line like "spent 250 on Zomato lunch"
   into a draft { amt, type, cat, note, date }. Nothing here saves anything;
   the app fills its own form with the draft and the person taps Save.

   Shared with Gullak (same file there), so both apps read speech the same way:
     VoiceEntry.supported()            -> true if the browser can listen
     VoiceEntry.listen({lang, onText, onEnd, onError}) -> {stop()}
     VoiceEntry.parse(text, {cats, incomeCats, defaultCat, defaultIncomeCat, now})
   Speech is turned into text by the browser itself (on iPhone, Apple's
   dictation service). Parsing runs on the device. */
(function (root) {
  "use strict";

  function nfc(s) { return String(s || "").normalize ? String(s || "").normalize("NFC") : String(s || ""); }

  // ---------- numbers ----------
  var UNITS = {
    zero: 0, one: 1, two: 2, three: 3, four: 4, five: 5, six: 6, seven: 7, eight: 8, nine: 9,
    ten: 10, eleven: 11, twelve: 12, thirteen: 13, fourteen: 14, fifteen: 15, sixteen: 16,
    seventeen: 17, eighteen: 18, nineteen: 19, twenty: 20, thirty: 30, forty: 40, fourty: 40,
    fifty: 50, sixty: 60, seventy: 70, eighty: 80, ninety: 90,
    // Hindi, written in English letters
    ek: 1, teen: 3, char: 4, chaar: 4, paanch: 5, panch: 5, chhe: 6, chhah: 6, chah: 6,
    aath: 8, das: 10, gyarah: 11, gyaarah: 11, barah: 12, baarah: 12, terah: 13, chaudah: 14,
    pandrah: 15, solah: 16, satrah: 17, atharah: 18, unnis: 19, bees: 20, pachees: 25,
    pachchis: 25, pachis: 25, tees: 30, chalis: 40, chaalis: 40, pachas: 50, pachaas: 50,
    sattar: 70, assi: 80, nabbe: 90,
    // Hindi, Devanagari
    "एक": 1, "दो": 2, "तीन": 3, "चार": 4, "पांच": 5, "पाँच": 5, "छह": 6, "छः": 6, "सात": 7,
    "आठ": 8, "नौ": 9, "दस": 10, "ग्यारह": 11, "बारह": 12, "तेरह": 13, "चौदह": 14, "पंद्रह": 15,
    "सोलह": 16, "सत्रह": 17, "अठारह": 18, "उन्नीस": 19, "बीस": 20, "पच्चीस": 25, "तीस": 30,
    "चालीस": 40, "पचास": 50, "साठ": 60, "सत्तर": 70, "अस्सी": 80, "नब्बे": 90
  };
  // Words that are also everyday words; only count them next to "sau", "hazaar", "rupees" etc.
  var SHY = { "do": 2, no: 9, nau: 9, sat: 7, saat: 7, saath: 60 };
  var MULT = {
    hundred: 100, sau: 100, "सौ": 100,
    thousand: 1000, k: 1000, hazaar: 1000, hazar: 1000, hajar: 1000, hajaar: 1000, "हज़ार": 1000, "हजार": 1000,
    lakh: 100000, lakhs: 100000, lac: 100000, "लाख": 100000
  };
  var FRACT = { dedh: 1.5, derh: 1.5, "डेढ़": 1.5, dhai: 2.5, dhaai: 2.5, "ढाई": 2.5 };
  var PLUS_HALF = { sade: 0.5, saade: 0.5, sadhe: 0.5, saadhe: 0.5, "साढ़े": 0.5 };
  var CURRENCY = { rupees: 1, rupee: 1, rs: 1, inr: 1, bucks: 1, rupaye: 1, rupaiye: 1, rupay: 1, rupiya: 1, "रुपये": 1, "रुपए": 1, "रुपया": 1, "रु": 1 };

  function norm(map) { var o = {}; Object.keys(map).forEach(function (k) { o[nfc(k)] = map[k]; }); return o; }
  UNITS = norm(UNITS); MULT = norm(MULT); FRACT = norm(FRACT); PLUS_HALF = norm(PLUS_HALF); CURRENCY = norm(CURRENCY);

  function isDigitTok(t) { return /^\d+(\.\d+)?$/.test(t); }
  function numWord(t, next) {
    if (isDigitTok(t)) return parseFloat(t);
    if (t in UNITS) return UNITS[t];
    if (t in SHY && next && (next in MULT || next in CURRENCY)) return SHY[t];
    return null;
  }

  // Reads one amount starting at token i. Returns {value, end} or null.
  function readNumber(toks, i) {
    var total = 0, group = 0, used = false, j = i, half = 0, lastSmall = null;
    if (toks[j] in PLUS_HALF && j + 1 < toks.length) { half = PLUS_HALF[toks[j]]; j++; }
    for (; j < toks.length; j++) {
      var t = toks[j], nx = toks[j + 1];
      if (t in FRACT) { group += FRACT[t]; used = true; lastSmall = null; continue; }
      var v = numWord(t, nx);
      if (v !== null) {
        // "one fifty" = 150, "two fifty" = 250
        if (lastSmall !== null && lastSmall >= 1 && lastSmall <= 9 && v >= 10 && v < 100 && !isDigitTok(t)) {
          group = group - lastSmall + lastSmall * 100 + v; lastSmall = null; used = true; continue;
        }
        if (used && isDigitTok(t) && group > 0) break; // two separate numbers
        if (group % 100 >= 20 && group % 10 === 0 && v < 10) group += v;      // twenty five
        else if (group && group % 100 === 0 && v < 100) group += v;           // three hundred fifty
        else if (group) break;
        else group = v;
        lastSmall = (!isDigitTok(t) && v < 10) ? v : null;
        used = true; continue;
      }
      if (t in MULT && used) {
        var m = MULT[t];
        if (m === 100) group = (group + half) * 100;
        else { total += (group + half) * m; group = 0; }
        half = 0; lastSmall = null; continue;
      }
      if (t === "and" && used && toks[j + 1] && numWord(toks[j + 1], toks[j + 2]) !== null && !isDigitTok(toks[j + 1])) continue;
      break;
    }
    if (!used) return null;
    var value = total + group + half;
    return value > 0 ? { value: Math.round(value * 100) / 100, end: j } : null;
  }

  // ---------- dates ----------
  var MONTHS = { jan: 0, january: 0, feb: 1, february: 1, mar: 2, march: 2, apr: 3, april: 3, may: 4, jun: 5, june: 5,
    jul: 6, july: 6, aug: 7, august: 7, sep: 8, sept: 8, september: 8, oct: 9, october: 9, nov: 10, november: 10, dec: 11, december: 11 };
  function iso(d) { return new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10); }
  function daysAgo(now, n) { var d = new Date(now.getFullYear(), now.getMonth(), now.getDate()); d.setDate(d.getDate() - n); return d; }

  // Finds a date phrase; marks its tokens as used. Returns a Date or null.
  function readDate(toks, used, now) {
    for (var i = 0; i < toks.length; i++) {
      var t = toks[i];
      if (t === "day" && toks[i + 1] === "before" && toks[i + 2] === "yesterday") { used[i] = used[i + 1] = used[i + 2] = 1; return daysAgo(now, 2); }
      if (t === "yesterday" || t === "kal" || t === nfc("कल")) { used[i] = 1; return daysAgo(now, 1); }
      if (t === "parso" || t === "parson" || t === nfc("परसों")) { used[i] = 1; return daysAgo(now, 2); }
      if (t === "today" || t === "aaj" || t === nfc("आज")) { used[i] = 1; return daysAgo(now, 0); }
      if (/^\d{1,2}$/.test(t) && (toks[i + 1] === "days" || toks[i + 1] === "din") && (toks[i + 2] === "ago" || toks[i + 2] === "pehle" || toks[i + 2] === "pahle")) {
        used[i] = used[i + 1] = used[i + 2] = 1; return daysAgo(now, +t);
      }
      // "15 dec", "15th december", "dec 15"
      var dayTok = null, monTok = null;
      if (/^\d{1,2}$/.test(t)) {
        var k = i + 1; if (/^(st|nd|rd|th)$/.test(toks[k] || "")) k++; if (toks[k] === "of") k++;
        if (toks[k] in MONTHS) { dayTok = i; monTok = k; }
      } else if (t in MONTHS && t !== "may" && /^\d{1,2}$/.test(toks[i + 1] || "")) { monTok = i; dayTok = i + 1; }
      else if (t === "may" && /^\d{1,2}$/.test(toks[i + 1] || "")) { monTok = i; dayTok = i + 1; }
      if (dayTok !== null) {
        var day = +toks[dayTok], mon = MONTHS[toks[monTok]];
        if (day >= 1 && day <= 31) {
          var d = new Date(now.getFullYear(), mon, day);
          if (d > now) d = new Date(now.getFullYear() - 1, mon, day);
          for (var x = Math.min(dayTok, monTok); x <= Math.max(dayTok, monTok); x++) used[x] = 1;
          return d;
        }
      }
    }
    return null;
  }

  // ---------- words ----------
  // "aaya" (came) is left out: "bill aaya 500" is a spend.
  var INCOME_WORDS = ["received", "credited", "income", "earned", "salary", "refund", "cashback", "mila", "mili", "mile",
    "मिला", "मिली", "मिले", "सैलरी", "वेतन"].map(nfc);
  var GOT_INCOME = ["salary", "refund", "cashback", "money", "payment", "paid", "back"];
  // Taken out anywhere in the note.
  var STRONG = ["i", "i've", "ive", "just", "spent", "spend", "spending", "paid", "pay", "gave", "bought", "purchased",
    "received", "credited", "earned", "expense", "income", "add", "added", "entry", "st", "nd", "rd", "th",
    "maine", "mene", "kharcha", "kharch", "kharche", "kiye", "kiya", "kie", "kar", "diye", "diya", "die", "hai", "hain", "tha",
    "mila", "mili", "mile", "aaya", "aayi", "aaye", "aya", "money", "paise", "paisa",
    "मैंने", "मैने", "खर्च", "किए", "किये", "किया", "दिए", "दिये", "दिया", "है", "थे", "था", "मिला", "मिली", "मिले"].map(nfc);
  // Taken out only at the start or end, so "Uber to office" keeps its "to".
  var WEAK = ["for", "on", "at", "of", "the", "a", "an", "to", "in", "from", "with", "and", "me", "my", "got",
    "ka", "ke", "ki", "ko", "pe", "par", "liye", "lie", "mein", "mai", "se",
    "का", "के", "की", "को", "पर", "में", "लिए", "से"].map(nfc);
  function set(a) { var o = {}; a.forEach(function (w) { o[w] = 1; }); return o; }
  var STRONG_SET = set(STRONG), WEAK_SET = set(WEAK);

  function tokenize(text) {
    var s = nfc(text)
      .replace(/[०-९]/g, function (c) { return String(c.charCodeAt(0) - 0x0966); })
      .replace(/₹/g, " rs ")
      .replace(/(\d),(?=\d)/g, "$1")
      .replace(/(\d)([^\d\s.])/g, "$1 $2")
      .replace(/([^\d\s.])(\d)/g, "$1 $2")
      .replace(/(\d)\.(\d)/g, "$1\u0001$2").replace(/\./g, " ").replace(/\u0001/g, ".");
    var raw = s.split(/[\s,!?;:()"“”]+/).filter(Boolean);
    return { raw: raw, low: raw.map(function (w) { return w.toLowerCase(); }) };
  }

  function findKeyword(low, list) {
    // returns index of first match, or -1. list items may be several words.
    var best = -1;
    list.forEach(function (kw) {
      var parts = nfc(kw).toLowerCase().split(" ");
      for (var i = 0; i + parts.length <= low.length; i++) {
        var ok = true;
        for (var p = 0; p < parts.length; p++) {
          var tok = low[i + p], w = parts[p];
          if (!(tok === w || (w.length >= 4 && tok.indexOf(w) === 0 && tok.length <= w.length + 2))) { ok = false; break; }
        }
        if (ok) { if (best < 0 || i < best) best = i; break; }
      }
    });
    return best;
  }

  function parse(text, opt) {
    opt = opt || {};
    var now = opt.now || new Date();
    var tk = tokenize(text), low = tk.low, raw = tk.raw;
    var used = low.map(function () { return 0; });
    var out = { amt: null, type: "exp", cat: null, note: "", date: null, amounts: 0, heard: String(text || "").trim() };
    if (!low.length) return out;

    var d = readDate(low, used, now);
    if (d) out.date = iso(d);

    // amounts
    var found = [];
    for (var i = 0; i < low.length; i++) {
      if (used[i]) continue;
      var n = readNumber(low, i);
      if (n) {
        var cur = (low[i - 1] in CURRENCY) || (low[n.end] in CURRENCY);
        found.push({ value: n.value, start: i, end: n.end, cur: cur });
        i = n.end - 1;
      }
    }
    out.amounts = found.length;
    if (found.length) {
      var pick = found.filter(function (f) { return f.cur; })[0] ||
        found.slice().sort(function (a, b) { return b.value - a.value; })[0];
      out.amt = pick.value;
      for (var u = pick.start; u < pick.end; u++) used[u] = 1;
      if (low[pick.start - 1] in CURRENCY) used[pick.start - 1] = 1;
    }
    low.forEach(function (w, k) { if (w in CURRENCY) used[k] = 1; });

    // income or expense
    var gi = low.indexOf("got");
    if (INCOME_WORDS.some(function (w) { return low.indexOf(w) >= 0; }) ||
        (gi >= 0 && (GOT_INCOME.indexOf(low[gi + 1]) >= 0 || low.indexOf("from") > gi))) out.type = "inc";
    if (out.type === "inc" && gi >= 0) used[gi] = 1;

    // category
    var list = out.type === "inc" ? (opt.incomeCats || []) : (opt.cats || []);
    var bestCat = null, bestAt = Infinity;
    list.forEach(function (c) {
      var at = findKeyword(low, c.words || []);
      if (at >= 0 && at < bestAt) { bestAt = at; bestCat = c.id; }
    });
    out.cat = bestCat || (out.type === "inc" ? opt.defaultIncomeCat : opt.defaultCat) || null;

    // note: what is left after taking out the amount, date and filler words
    var keep = [];
    raw.forEach(function (w, k) { if (!used[k] && !STRONG_SET[low[k]]) keep.push(w); });
    while (keep.length && WEAK_SET[keep[0].toLowerCase()]) keep.shift();
    while (keep.length && WEAK_SET[keep[keep.length - 1].toLowerCase()]) keep.pop();
    var note = keep.join(" ").replace(/\s+/g, " ").trim();
    if (note) note = note.charAt(0).toUpperCase() + note.slice(1);
    out.note = note.slice(0, 200);
    return out;
  }

  // ---------- listening ----------
  function Rec() { return root.SpeechRecognition || root.webkitSpeechRecognition || null; }
  function supported() { return !!Rec(); }

  function listen(o) {
    o = o || {};
    var R = Rec();
    if (!R) { if (o.onError) o.onError("unsupported"); return { stop: function () {} }; }
    var r = new R(), text = "", done = false, quiet = null;
    r.lang = o.lang || "en-IN";
    r.continuous = false;
    r.interimResults = true;
    r.maxAlternatives = 1;
    function finish() { if (done) return; done = true; clearTimeout(quiet); if (o.onEnd) o.onEnd(text.trim()); }
    r.onresult = function (e) {
      var s = "";
      for (var i = 0; i < e.results.length; i++) s += e.results[i][0].transcript;
      text = s;
      if (o.onText) o.onText(text.trim());
      // Some phones keep listening after you stop talking; stop after a short pause.
      clearTimeout(quiet);
      quiet = setTimeout(function () { try { r.stop(); } catch (x) {} }, 2200);
    };
    r.onerror = function (e) {
      var c = (e && e.error) || "error";
      if (c === "no-speech" || c === "aborted") return; // onend follows and reports what was heard
      done = true; clearTimeout(quiet);
      if (o.onError) o.onError(c);
    };
    r.onend = finish;
    try { r.start(); } catch (x) { done = true; if (o.onError) o.onError("start"); }
    return { stop: function () { try { r.stop(); } catch (x) {} } };
  }

  var api = { parse: parse, listen: listen, supported: supported };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  root.VoiceEntry = api;
})(typeof window !== "undefined" ? window : globalThis);
