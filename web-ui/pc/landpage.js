/* 绿果 Web 分类页：landpage/v 频道定义、子句并集分页器与选项映射。 */
(function () {
  'use strict';

  function one(field, values) {
    return values.map(function (v) {
      var o = {};
      o[field] = v;
      return o;
    });
  }

  function and(field1, value1, field2, values) {
    return values.map(function (v) {
      var o = {};
      o[field1] = value1;
      o[field2] = v;
      return o;
    });
  }

  function ch(id, label, category, clauses) {
    return { id: id, label: label, category: category, clauses: clauses };
  }

  var CHANNELS = [
    // 题材向
    ch('fantasy', '玄幻奇幻', '题材向', one('theme', ['玄幻', '奇幻', '魔幻']).concat(one('background', ['异界', '游戏世界']))),
    ch('plot_twist', '反转', '题材向', one('theme', ['剧情', '反转']).concat(one('setting', ['反套路主角']))),
    ch('action_adventure', '动作冒险', '题材向', one('theme', ['动作', '冒险']).concat(one('setting', ['拳击手']))),
    ch('scifi_future', '科幻', '题材向', one('theme', ['科幻']).concat(one('background', ['未来', '星际']))),
    ch('romance', '爱情', '题材向', one('theme', ['爱情']).concat(one('setting', ['痴情']))),
    ch('family_baby', '家庭萌宝', '题材向', one('theme', ['家庭', '家族', '萌宝']).concat(one('setting', ['团宠', '神童']))),
    ch('costume_romance', '古装爱情', '题材向', and('theme', '爱情', 'background', ['古代', '架空', '多朝代'])),
    ch('urban_career', '都市职业', '题材向', one('background', ['职场', '商界'])
      .concat(and('setting', '医生', 'background', ['现代']))
      .concat(and('setting', '律师', 'background', ['现代']))
      .concat(and('setting', '商界精英', 'background', ['现代']))
      .concat(and('setting', '特工', 'background', ['现代']))),
    ch('comedy', '喜剧', '题材向', one('theme', ['喜剧']).concat(one('setting', ['戏精', '作精', '古灵精怪']))),
    ch('pet', '宠物', '题材向', one('setting', ['萌宠', '锦鲤'])),
    ch('food', '美食', '题材向', one('setting', ['厨师', '厨娘'])),
    ch('war_disaster', '战争灾难', '题材向', one('theme', ['战争', '灾难']).concat(one('background', ['乱世']))),
    ch('zhiguai', '志怪', '题材向', one('theme', ['志怪']).concat(one('setting', ['诡物', '神怪']))),
    ch('thriller_horror', '惊悚恐怖', '题材向', one('theme', ['惊悚', '恐怖']).concat(one('setting', ['变异体']))),

    // 人设向
    ch('comeback', '逆袭', '人设向', one('setting', ['小人物', '市井英雄', '逆境少年', '反套路主角', '灰姑娘', '落魄女主', '废柴']).concat(one('theme', ['成长']))),
    ch('sweet_love', '甜宠', '人设向', one('setting', ['甜妹', '宠妻', '宠夫', '欢喜冤家', '年龄差', '白月光'])),
    ch('strong_male', '大男主', '人设向', one('setting', ['大男主', '天之骄子', '热血硬汉', '无敌强者'])),
    ch('strong_female', '大女主', '人设向', one('setting', ['大女主', '商界女王', '直爽女主', '美强惨', '清冷女主'])),
    ch('mystery_detective', '悬疑探案', '人设向', one('theme', ['悬疑']).concat(one('setting', ['法医', '仵作', '律师', '毒士']))),
    ch('gifted', '天赋异禀', '人设向', one('setting', ['神女', '血脉错位', '天生灵骨', '银发', '天才', '神童'])),
    ch('power_couple', '强强联合', '人设向', one('setting', ['强强联合', '商界精英', '业界精英', '天才', '心思缜密', '杀伐果断'])),
    ch('cold_contrast', '高冷反差', '人设向', one('setting', ['高冷', '高冷克制', '外冷内热', '嘴硬心软', '反差萌', '反差强'])),
    ch('big_shot', '大佬', '人设向', one('setting', ['深藏不露', '传奇身份', '常胜', '无敌强者'])),
    ch('costume_politics', '古装权谋', '人设向', one('setting', ['女帝', '将军', '书生', '毒士'])),
    ch('age_gap', '年龄差', '人设向', one('setting', ['大叔', '年龄差', '年上', '年下'])),
    ch('wuxia', '侠客江湖', '人设向', one('setting', ['侠客', '剑客', '刺客杀手', '武林高手']).concat(one('background', ['江湖']))),
    ch('slice_of_life', '生活', '人设向', one('setting', ['亲缘纠葛', '包租公', '毒舌', '群像'])),
    ch('fantasy_races', '异族幻想', '人设向', one('setting', ['狼人', '异族', '骑士', '龙族', '变异体'])),

    // 场景向
    ch('ancient_world', '古代', '场景向', one('theme', ['古装']).concat(one('background', ['古代', '架空', '多朝代']))),
    ch('modern_urban', '现代', '场景向', one('theme', ['都市']).concat(one('background', ['现代', '职场', '商界', '世家']))),
    ch('period_drama', '年代', '场景向', one('theme', ['年代'])),
    ch('youth_campus', '青春校园', '场景向', one('theme', ['青春']).concat(one('background', ['校园'])).concat(one('setting', ['校园焦点', '乖乖女', '不羁少年']))),
    ch('wild_imagination', '脑洞', '场景向', one('background', ['未来', '星际', '异界', '游戏世界']).concat(one('theme', ['科幻', '奇幻']))),
    ch('countryside', '乡村', '场景向', one('background', ['乡村'])),
    ch('showbiz', '娱乐圈', '场景向', one('background', ['星光']).concat(one('theme', ['综艺'])).concat(one('setting', ['主播']))),
    ch('republic_era', '民国', '场景向', one('background', ['民国']).concat(one('setting', ['少帅', '年代枭雄']))),
    ch('post_apocalyptic', '末世废土', '场景向', one('background', ['废土', '极寒', '高温', '洪荒', '海洋']))
  ];

  var CONTENT_CURATED = 'curated';
  var CONTENT_DETAILED = 'detailed';
  var TOGGLE_GROUPS = ['genre', 'orient', 'sort', 'status', 'gender', 'days'];
  var COMMON_FILTERS = ['sort', 'status', 'gender', 'days'];
  var DETAIL_FILTERS = ['theme', 'setting', 'background'];
  var OFFICIAL = {
    theme: ['战争', '家庭', '剧情', '恐怖', '动作', '爱情', '悬疑', '成长', '传奇', '冒险',
      '魔幻', '家族', '萌宝', '志怪', '古装', '玄幻', '奇幻', '年代', '都市', '青春',
      '喜剧', '科幻', '灾难', '综艺', '反转', '惊悚'],
    setting: ['大女主', '团宠', '直爽女主', '大男主', '强强联合', '商界精英', '亲缘纠葛', '神女',
      '忠诚男主', '天之骄子', '热血硬汉', '群像', '大叔', '美强惨', '小人物', '反套路主角',
      '市井英雄', '商界女王', '常胜', '深藏不露', '传奇身份', '无敌强者', '业界精英', '医生',
      '法医', '律师', '特工', '黑客', '厨师', '厨娘', '拳击手', '主播', '落魄女主',
      '血脉错位', '侠客', '剑客', '刺客杀手', '武林高手', '少帅'],
    background: ['现代', '乡村', '民国', '方言', '游戏世界', '古代', '未来', '架空', '校园', '职场',
      '商界', '异界', '江湖', '世家', '星光', '星际', '荒岛']
  };

  function labelMaps(options) {
    var maps = {};
    var groups = (options && options.groups) || [];
    groups.forEach(function (g) {
      var key = g.key;
      var m = maps[key] || (maps[key] = {});
      (g.options || []).forEach(function (o) {
        if (o && o.label) m[o.label] = o.id;
      });
    });
    return maps;
  }

  function resolveChannels(options) {
    var maps = labelMaps(options);
    var out = [];
    CHANNELS.forEach(function (c) {
      var queries = [];
      c.clauses.forEach(function (clause) {
        var q = {};
        var ok = true;
        Object.keys(clause).forEach(function (field) {
          var byLabel = maps[field];
          if (!byLabel) { ok = false; return; }
          var id = byLabel[clause[field]];
          if (!id) { ok = false; return; }
          q[field] = id;
        });
        if (ok && Object.keys(q).length) queries.push(q);
      });
      if (queries.length) out.push({ id: c.id, label: c.label, category: c.category, queries: queries });
    });
    return out;
  }

  function mergeOptions(optionsList) {
    var groupsByKey = {};
    var order = [];
    optionsList.forEach(function (opts) {
      ((opts && opts.groups) || []).forEach(function (g) {
        var key = g.key;
        var acc = groupsByKey[key];
        if (!acc) {
          acc = groupsByKey[key] = { key: key, label: g.label, options: [], seen: {} };
          order.push(key);
        }
        (g.options || []).forEach(function (o) {
          var label = o && o.label ? o.label : '';
          if (!label || acc.seen[label]) return;
          acc.seen[label] = 1;
          acc.options.push({ id: o.id === '' ? '' : label, label: label });
        });
      });
    });
    order.forEach(function (key) {
      var g = groupsByKey[key];
      if (key === 'theme' || key === 'setting' || key === 'background') {
        var byLabel = {};
        g.options.forEach(function (o) { if (o.id !== '') byLabel[o.label] = o; });
        var visible = [{ id: '', label: '全部' }];
        (OFFICIAL[key] || []).forEach(function (label) {
          if (byLabel[label]) visible.push(byLabel[label]);
        });
        g.options = visible;
        return;
      }
      var hasEmpty = false;
      g.options.forEach(function (o) {
        if (o.id === '') { o.label = '全部'; hasEmpty = true; }
      });
      if (!hasEmpty) g.options.unshift({ id: '', label: '全部' });
    });
    return { groups: order.map(function (k) { return groupsByKey[k]; }) };
  }

  function defaultSettings() {
    return { contentMode: CONTENT_CURATED, disabled: ['gender', 'days'] };
  }

  function normalizeSettings(raw) {
    var out = defaultSettings();
    if (raw && raw.contentMode === CONTENT_DETAILED) out.contentMode = CONTENT_DETAILED;
    if (raw && Array.isArray(raw.disabled)) {
      raw.disabled.forEach(function (g) {
        if (TOGGLE_GROUPS.indexOf(g) >= 0 && out.disabled.indexOf(g) < 0) out.disabled.push(g);
      });
    }
    return out;
  }

  function loadSettings() {
    return normalizeSettings(LV.get('categoryFilterSettings'));
  }

  function saveSettings(state) {
    var s = normalizeSettings(state);
    LV.set('categoryFilterSettings', s);
    return s;
  }

  function isEnabled(state, group) {
    return TOGGLE_GROUPS.indexOf(group) >= 0 && (state.disabled || []).indexOf(group) < 0;
  }

  function createState(settings) {
    var s = normalizeSettings(settings);
    return { contentMode: s.contentMode, disabled: s.disabled.slice(), genre: 'all', orient: 'all', channel: '', selected: {} };
  }

  function normalizeState(state) {
    var settings = normalizeSettings(state);
    var out = {
      contentMode: settings.contentMode,
      disabled: settings.disabled.slice(),
      genre: state && state.genre ? state.genre : 'all',
      orient: state && state.orient ? state.orient : 'all',
      channel: state && state.channel ? state.channel : '',
      selected: {}
    };
    if (state && state.selected) {
      Object.keys(state.selected).forEach(function (k) {
        if (state.selected[k]) out.selected[k] = state.selected[k];
      });
    }
    if (!isEnabled(out, 'genre')) out.genre = 'all';
    if (!isEnabled(out, 'orient')) out.orient = 'all';
    COMMON_FILTERS.forEach(function (key) {
      if (!isEnabled(out, key)) delete out.selected[key];
    });
    if (out.contentMode === CONTENT_CURATED) {
      DETAIL_FILTERS.forEach(function (key) { delete out.selected[key]; });
    } else {
      out.channel = '';
    }
    return out;
  }

  function toggleGroup(state, group) {
    if (TOGGLE_GROUPS.indexOf(group) < 0) return state;
    if (!Array.isArray(state.disabled)) state.disabled = [];
    if (!state.selected) state.selected = {};
    if (isEnabled(state, group)) {
      if (state.disabled.indexOf(group) < 0) state.disabled.push(group);
      if (group === 'genre') state.genre = 'all';
      else if (group === 'orient') state.orient = 'all';
      else delete state.selected[group];
    } else {
      state.disabled = state.disabled.filter(function (g) { return g !== group; });
    }
    saveSettings(state);
    return state;
  }

  function setContentMode(state, mode) {
    var next = mode === CONTENT_DETAILED ? CONTENT_DETAILED : CONTENT_CURATED;
    if (!state.selected) state.selected = {};
    if (next !== state.contentMode) {
      if (next === CONTENT_CURATED) {
        DETAIL_FILTERS.forEach(function (key) { delete state.selected[key]; });
      } else {
        state.channel = '';
      }
      state.contentMode = next;
    }
    saveSettings(state);
    return state;
  }

  function genresFor(state) {
    var g = state && state.genre ? state.genre : 'all';
    return g === 'all' ? ['comic_series', 'ai_series', 'short_play'] : [g];
  }

  function hasGroup(options, key) {
    var groups = (options && options.groups) || [];
    for (var i = 0; i < groups.length; i++) {
      if (groups[i] && groups[i].key === key) return true;
    }
    return false;
  }

  function resolvedChannel(resolvedByGenre, genre, channelId) {
    var list = resolvedByGenre && resolvedByGenre[genre];
    if (!list) return null;
    if (Array.isArray(list)) {
      for (var i = 0; i < list.length; i++) if (list[i] && list[i].id === channelId) return list[i];
      return null;
    }
    return list[channelId] || null;
  }

  function channelAvailable(resolvedByGenre, genres, channelId) {
    if (!channelId) return false;
    for (var i = 0; i < genres.length; i++) {
      if (resolvedChannel(resolvedByGenre, genres[i], channelId)) return true;
    }
    return false;
  }

  function commonSelection(state, maps, options) {
    var out = {};
    COMMON_FILTERS.forEach(function (key) {
      var label = state.selected[key];
      if (!label || !hasGroup(options, key)) return;
      var byLabel = maps[key];
      var id = byLabel && byLabel[label];
      if (id) out[key] = id;
    });
    return out;
  }

  function buildQueries(rawState, optByGenre, resolvedByGenre, genres) {
    var state = normalizeState(rawState);
    var gs = genres && genres.length ? genres : genresFor(state);
    var queries = [];
    if (state.contentMode === CONTENT_CURATED) {
      var eff = state.channel || '';
      if (eff && !channelAvailable(resolvedByGenre, gs, eff)) eff = '';
      gs.forEach(function (g) {
        var options = optByGenre && optByGenre[g];
        var maps = labelMaps(options);
        var common = commonSelection(state, maps, options);
        if (eff) {
          var resolved = resolvedChannel(resolvedByGenre, g, eff);
          if (resolved && resolved.queries && resolved.queries.length) {
            resolved.queries.forEach(function (q) {
              queries.push({ genre: g, selected: Object.assign({}, q, common) });
            });
          }
          return;
        }
        queries.push({ genre: g, selected: common });
      });
      return queries;
    }
    var allGenres = state.genre === 'all';
    gs.forEach(function (g) {
      var options = optByGenre && optByGenre[g];
      var maps = labelMaps(options);
      var sel = commonSelection(state, maps, options);
      var missing = false;
      DETAIL_FILTERS.forEach(function (key) {
        var label = state.selected[key];
        if (!label || missing) return;
        if (!hasGroup(options, key)) {
          if (allGenres) missing = true;
          return;
        }
        var byLabel = maps[key];
        var id = byLabel && byLabel[label];
        if (!id) {
          if (allGenres) missing = true;
          return;
        }
        sel[key] = id;
      });
      if (!missing) queries.push({ genre: g, selected: sel });
    });
    return queries;
  }

  async function pool(tasks, limit) {
    var results = new Array(tasks.length);
    var idx = 0;
    async function worker() {
      while (idx < tasks.length) {
        var i = idx++;
        try {
          results[i] = { ok: true, value: await tasks[i]() };
        } catch (e) {
          results[i] = { ok: false, error: e };
        }
      }
    }
    var workers = [];
    var n = Math.min(Math.max(1, limit || 4), tasks.length);
    for (var i = 0; i < n; i++) workers.push(worker());
    await Promise.all(workers);
    return results;
  }

  function MergePager(queries, filterFn) {
    this.states = (queries || []).map(function (q) {
      return {
        genre: q.genre || 'short_play',
        selected: q.selected || {},
        cursor: 0,
        session: '',
        more: true,
        failed: false,
        queue: []
      };
    });
    this.seen = Object.create(null);
    this.filterFn = filterFn || function () { return true; };
    this.cancelled = false;
  }

  MergePager.prototype.cancel = function () { this.cancelled = true; };

  MergePager.prototype.hasMore = function () {
    for (var i = 0; i < this.states.length; i++) {
      var s = this.states[i];
      if (s.more || s.queue.length) return true;
    }
    return false;
  };

  MergePager.prototype.drain = function (out, want) {
    var progressed = true;
    while (out.length < want && progressed) {
      progressed = false;
      for (var i = 0; i < this.states.length; i++) {
        if (out.length >= want) break;
        var s = this.states[i];
        if (s.queue.length) {
          out.push(s.queue.shift());
          progressed = true;
        }
      }
    }
  };

  MergePager.prototype.loadPage = async function (want, maxRounds) {
    want = want || 24;
    maxRounds = maxRounds || 4;
    var out = [];
    if (this.cancelled) return { items: out, more: false };
    this.drain(out, want);
    var rounds = 0;
    var lastErr = null;
    var failedThisCall = new Set();
    while (!this.cancelled && out.length < want && rounds < maxRounds && this.hasMore()) {
      var active = [];
      for (var i = 0; i < this.states.length; i++) {
        var st = this.states[i];
        if (st.more && !st.queue.length && !failedThisCall.has(st)) active.push(st);
      }
      if (!active.length) break;
      var remaining = want - out.length;
      var per = Math.max(4, Math.min(18, Math.ceil(remaining / active.length) + 2));
      var self = this;
      var tasks = active.map(function (st) {
        return async function () {
          var q = { genre: st.genre, offset: st.cursor, limit: per, session: st.session };
          var sel = [];
          Object.keys(st.selected).forEach(function (k) {
            if (st.selected[k]) sel.push(k + ':' + st.selected[k]);
          });
          if (sel.length) q.sel = sel;
          return await LV.api('/api/landpage', { query: q, ttl: 0 });
        };
      });
      var results = await pool(tasks, 4);
      var anySuccess = false;
      results.forEach(function (res, idx) {
        var st = active[idx];
        if (!res || !res.ok) {
          st.failed = true;
          failedThisCall.add(st);
          lastErr = (res && res.error) || new Error('加载失败');
          return;
        }
        var r = res.value || {};
        anySuccess = true;
        st.failed = false;
        st.cursor = +r.next || 0;
        st.session = r.session || '';
        st.more = !!r.more;
        (r.items || []).forEach(function (item) {
          if (!item || !item.id || self.seen[item.id]) return;
          if (!self.filterFn(item)) return;
          self.seen[item.id] = 1;
          st.queue.push(item);
        });
      });
      if (self.cancelled) return { items: [], more: false };
      self.drain(out, want);
      rounds++;
      if (out.length >= want) break;
      if (!anySuccess) {
        if (!out.length && lastErr) throw lastErr;
        break;
      }
    }
    var more = this.hasMore();
    if (!out.length && lastErr && more) throw lastErr;
    return { items: out, more: more };
  };

  LV.Landpage = {
    CHANNELS: CHANNELS,
    CONTENT_CURATED: CONTENT_CURATED,
    CONTENT_DETAILED: CONTENT_DETAILED,
    TOGGLE_GROUPS: TOGGLE_GROUPS,
    labelMaps: labelMaps,
    resolveChannels: resolveChannels,
    mergeOptions: mergeOptions,
    loadSettings: loadSettings,
    saveSettings: saveSettings,
    createState: createState,
    normalizeState: normalizeState,
    toggleGroup: toggleGroup,
    setContentMode: setContentMode,
    isEnabled: isEnabled,
    genresFor: genresFor,
    buildQueries: buildQueries,
    MergePager: MergePager
  };
})();
