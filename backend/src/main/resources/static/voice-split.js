/* ContriBox voice entry, the group part: finds who paid and who shares the
   expense in a spoken line, using the names of the group's members, e.g.
     "Rahul paid 1200 for dinner with Priya and me"
     "maine 900 diye cab ke, Rahul aur Priya ke saath"
   It takes those words out and hands the rest to VoiceEntry.parse
   (voice-entry.js) for the amount, date and what it was for.
   Nothing here saves anything; the form is filled as a draft.

   VoiceSplit.read(text, members, myId, now)
     members: [{id, name}], myId: the person's own member id
     -> {amt, note, date, amounts, payer, people}
        payer:  member id (the person themself unless someone else is named as paying)
        people: member ids to split between, or null for "everyone" */
(function (root) {
  "use strict";

  function nfc(s) { s = String(s || ""); return s.normalize ? s.normalize("NFC") : s; }
  function set(a) { var o = {}; a.forEach(function (w) { o[nfc(w)] = 1; }); return o; }

  // "I", "me", "maine"… mean the person using the app.
  var ME = set(["i", "me", "my", "myself", "mine", "maine", "mene", "mujhe", "mera", "meri", "mere",
    "मैंने", "मैने", "मुझे", "मेरा", "मेरी", "मैं"]);
  // Said as the payer: "I paid", "maine diye".
  var ME_PAYER = set(["maine", "mene", "मैंने", "मैने"]);
  // "everyone", "sab" mean the whole group.
  var ALL = set(["everyone", "everybody", "all", "sab", "sabhi", "sabka", "sabke", "sabki", "group", "सब", "सभी", "सबके"]);
  // Words right after a name that make that person the payer.
  var PAID = set(["paid", "pays", "gave", "spent", "ne", "covered", "ने"]);
  // Only about splitting; never part of what it was for.
  var SPLIT = set(["split", "splitting", "divide", "divided", "equally", "between", "among", "amongst",
    "barabar", "baraabar", "बराबर", "share", "shared"]);
  // Small joining words; taken out only next to a name or another word taken out.
  var JOIN = set(["and", "with", "for", "by", "aur", "or", "&", "saath", "sath", "ke", "ka", "ki", "ko", "se",
    "the", "us", "we", "hum", "humne", "humara", "paid", "pay", "gave", "diye", "diya", "dono", "teeno",
    "और", "के", "का", "की", "को", "साथ", "से", "हम", "दोनों"]);

  function clean(w) { return nfc(w).toLowerCase().replace(/^[^\p{L}\p{N}₹&]+|[^\p{L}\p{N}₹&]+$/gu, "").replace(/['’]s$/, ""); }

  function read(text, members, myId, now) {
    members = members || [];
    var raw = nfc(text).replace(/(\d),(?=\d)/g, "$1").split(/[\s,!?;:()"“”]+/).filter(Boolean);
    var low = raw.map(clean);
    var mark = low.map(function () { return 0; });

    // Name forms: full name, and first name when no one else shares it.
    var firsts = {};
    members.forEach(function (m) { var f = clean(String(m.name || "").split(/\s+/)[0]); if (f) firsts[f] = (firsts[f] || 0) + 1; });
    var forms = [];
    members.forEach(function (m) {
      var parts = String(m.name || "").trim().split(/\s+/).map(clean).filter(Boolean);
      if (!parts.length) return;
      forms.push({ id: m.id, parts: parts });
      if (parts.length > 1 && firsts[parts[0]] === 1 && parts[0].length >= 2) forms.push({ id: m.id, parts: [parts[0]] });
    });
    forms.sort(function (a, b) { return b.parts.length - a.parts.length; });

    var hits = []; // {id, start, end}
    for (var i = 0; i < low.length; i++) {
      if (mark[i]) continue;
      for (var f = 0; f < forms.length; f++) {
        var p = forms[f].parts, ok = i + p.length <= low.length;
        for (var k = 0; ok && k < p.length; k++) if (low[i + k] !== p[k] || mark[i + k]) ok = false;
        if (ok) {
          hits.push({ id: forms[f].id, start: i, end: i + p.length });
          for (k = 0; k < p.length; k++) mark[i + k] = 1;
          i += p.length - 1;
          break;
        }
      }
    }

    // Who paid
    var payer = null, meSaid = false, all = false;
    low.forEach(function (w, j) {
      if (mark[j]) return;
      if (ME[w]) { meSaid = true; mark[j] = 1; if (payer === null && (ME_PAYER[w] || PAID[low[j + 1]])) payer = myId; }
      else if (ALL[w]) { all = true; mark[j] = 1; }
      else if (SPLIT[w]) mark[j] = 1;
    });
    hits.forEach(function (h) {
      if (payer !== null) return;
      if (PAID[low[h.end]]) { payer = h.id; mark[h.end] = 1; }
      else if (low[h.start - 1] === "by" && (low[h.start - 2] === "paid" || low[h.start - 2] === "covered")) { payer = h.id; mark[h.start - 1] = mark[h.start - 2] = 1; }
    });
    if (payer === null && low.some(function (w, j) { return w === "by" && (low[j - 1] === "paid") && ME[low[j + 1]]; })) payer = myId;
    if (payer === null) payer = myId;

    // Joining words next to anything taken out
    var changed = true;
    while (changed) {
      changed = false;
      for (var j = 0; j < low.length; j++) {
        if (mark[j] || !JOIN[low[j]]) continue;
        if ((j > 0 && mark[j - 1]) || (j + 1 < low.length && mark[j + 1])) { mark[j] = 1; changed = true; }
      }
    }

    // Who shares it
    var people = null;
    var named = hits.map(function (h) { return h.id; }).filter(function (id) { return id !== payer; });
    if (!all && named.length) {
      people = [payer].concat(named);
      if (meSaid && people.indexOf(myId) < 0) people.push(myId);
      people = people.filter(function (id, x) { return people.indexOf(id) === x; });
    }

    var rest = raw.filter(function (w, x) { return !mark[x]; }).join(" ");
    var V = root.VoiceEntry;
    var d = V ? V.parse(rest, { now: now || new Date() }) : { amt: null, note: rest, date: null, amounts: 0 };
    return { amt: d.amt, note: d.note, date: d.date, amounts: d.amounts, payer: payer, people: people, heard: String(text || "").trim() };
  }

  var api = { read: read };
  if (typeof module !== "undefined" && module.exports) module.exports = api;
  root.VoiceSplit = api;
})(typeof window !== "undefined" ? window : globalThis);
