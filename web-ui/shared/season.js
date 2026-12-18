(function () {
  var LV = (window.LV = window.LV || {});

  // 与 Android TV 端 SeasonTitle 保持同一套规则。
  var NUM = '0-9０-９零〇一二两三四五六七八九十百';
  var MAX_EXPLICIT = 999;
  var MAX_BARE = 99;
  var SEASON_SUFFIX = new RegExp('(?:第\\s*)?([' + NUM + ']+)\\s*[季部期]\\s*$');
  var BRACKET_SEASON = new RegExp('[【\\[（(]\\s*((?:第\\s*)?[' + NUM + ']+\\s*(?:[季部期])?)\\s*[】\\]）)]', 'g');
  var TRAILING_NUMBER = /([0-9０-９]+)\s*$/;
  var TRAILING_CHINESE_NUMBER = /([零〇一二两三四五六七八九十百]+)\s*$/;
  var NUM_RUN = new RegExp('[' + NUM + ']+');

  function digitValue(c) {
    if (c >= '0' && c <= '9') return c.charCodeAt(0) - 48;
    if (c >= '０' && c <= '９') return c.charCodeAt(0) - 0xFF10;
    return -1;
  }

  function chineseDigit(c) {
    switch (c) {
      case '零': case '〇': return 0;
      case '一': return 1;
      case '二': case '两': return 2;
      case '三': return 3;
      case '四': return 4;
      case '五': return 5;
      case '六': return 6;
      case '七': return 7;
      case '八': return 8;
      case '九': return 9;
      default: return -1;
    }
  }

  function parseDigits(raw) {
    if (!raw) return 0;
    var n = 0;
    for (var i = 0; i < raw.length; i++) {
      var d = digitValue(raw.charAt(i));
      if (d < 0) return 0;
      n = n * 10 + d;
      if (n > MAX_EXPLICIT) return 0;
    }
    return n;
  }

  function parseNumber(raw) {
    if (raw == null) return 0;
    var s = String(raw).replace(/\s+/g, '');
    if (!s) return 0;
    var allDigits = true;
    for (var i = 0; i < s.length; i++) {
      if (digitValue(s.charAt(i)) < 0) { allDigits = false; break; }
    }
    if (allDigits) return parseDigits(s);

    var total = 0, current = 0;
    for (var j = 0; j < s.length; j++) {
      var c = s.charAt(j);
      var d = chineseDigit(c);
      if (d >= 0) {
        current = d;
      } else if (c === '十') {
        if (current === 0) current = 1;
        total += current * 10;
        current = 0;
      } else if (c === '百') {
        if (current === 0) current = 1;
        total += current * 100;
        current = 0;
      } else {
        return 0;
      }
    }
    var n = total + current;
    return n > 0 ? n : 0;
  }

  function seasonNumber(title) {
    if (title == null) return 0;
    var t = String(title).trim();
    if (!t) return 0;

    var m = t.match(SEASON_SUFFIX);
    if (m) {
      var n = parseNumber(m[1]);
      if (n > 0 && n <= MAX_EXPLICIT) return n;
    }

    BRACKET_SEASON.lastIndex = 0;
    while ((m = BRACKET_SEASON.exec(t))) {
      var raw = m[1];
      var num = raw.match(NUM_RUN);
      if (!num) continue;
      var bn = parseNumber(num[0]);
      var explicit = raw.indexOf('第') >= 0 || raw.indexOf('季') >= 0
        || raw.indexOf('部') >= 0 || raw.indexOf('期') >= 0;
      var max = explicit ? MAX_EXPLICIT : MAX_BARE;
      if (bn > 0 && bn <= max) return bn;
    }

    m = t.match(TRAILING_NUMBER);
    if (m) {
      var tn = parseDigits(m[1]);
      if (tn > 0 && tn <= MAX_BARE) return tn;
    }

    m = t.match(TRAILING_CHINESE_NUMBER);
    if (m) {
      var cn = parseNumber(m[1]);
      if (cn > 0 && cn <= MAX_EXPLICIT) return cn;
    }
    return 0;
  }

  function badge(title) {
    var n = seasonNumber(title);
    return n > 0 ? String(n) : null;
  }

  function stripSeasonSuffix(title) {
    var value = String(title == null ? '' : title).trim();
    if (!value) return '';
    var clean = value.replace(SEASON_SUFFIX, '').trim();
    return clean || value;
  }

  function stripBracketSeasons(text) {
    var changed = false;
    var out = text.replace(BRACKET_SEASON, function (full, raw) {
      var num = raw.match(NUM_RUN);
      if (!num) return full;
      var n = parseNumber(num[0]);
      var explicit = raw.indexOf('第') >= 0 || raw.indexOf('季') >= 0
        || raw.indexOf('部') >= 0 || raw.indexOf('期') >= 0;
      var max = explicit ? MAX_EXPLICIT : MAX_BARE;
      if (n > 0 && n <= max) {
        changed = true;
        return '';
      }
      return full;
    });
    return changed ? out.trim() : text;
  }

  function groupKey(title) {
    var value = String(title == null ? '' : title).trim();
    if (!value) return '';
    var s = value;

    var m = s.match(SEASON_SUFFIX);
    if (m) {
      var sn = parseNumber(m[1]);
      if (sn > 0 && sn <= MAX_EXPLICIT) s = s.slice(0, m.index).trim();
    }

    s = stripBracketSeasons(s);

    m = s.match(TRAILING_NUMBER);
    if (m) {
      var tn = parseDigits(m[1]);
      if (tn > 0 && tn <= MAX_BARE) s = s.slice(0, m.index).trim();
    }
    m = s.match(TRAILING_CHINESE_NUMBER);
    if (m) {
      var cn = parseNumber(m[1]);
      if (cn > 0 && cn <= MAX_EXPLICIT) s = s.slice(0, m.index).trim();
    }
    return s || value;
  }

  LV.seasonTitle = {
    seasonNumber: seasonNumber,
    badge: badge,
    stripSeasonSuffix: stripSeasonSuffix,
    groupKey: groupKey
  };
})();
