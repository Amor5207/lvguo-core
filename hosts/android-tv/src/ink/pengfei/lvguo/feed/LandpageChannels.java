package ink.pengfei.lvguo.feed;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * TV 分类页“预置频道”：频道 = 若干子句的并集（OR）。
 * 每个子句内部是单值字段的交集（AND）；同层多值、跨层 OR 都拆成多个子句。
 * 每个频道最多 {@link #MAX_CLAUSES} 个子句，避免前端合并请求数膨胀。
 */
public final class LandpageChannels {
    public static final int MAX_CLAUSES = 10;
    private static final String TAG = "LandpageChannels";

    public static final class Clause {
        public final Map<String, String> filters;

        Clause(Map<String, String> filters) {
            this.filters = filters;
        }
    }

    public static final class Channel {
        public final String id;
        public final String label;
        public final String category;
        public final List<Clause> clauses;

        Channel(String id, String label, String category, List<Clause> clauses) {
            this.id = id;
            this.label = label;
            this.category = category;
            this.clauses = clauses;
        }
    }

    public static final class Resolved {
        public final Channel channel;
        /** 每个元素是一个单值/跨层 AND 查询条件，多个元素之间为 OR。 */
        public final List<JSONObject> queries;

        Resolved(Channel channel, List<JSONObject> queries) {
            this.channel = channel;
            this.queries = queries;
        }
    }

    private static final List<Channel> CHANNELS = build();

    private LandpageChannels() {}

    private static Clause one(String field, String value) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(field, value);
        return new Clause(m);
    }

    private static Clause and(String field1, String value1, String field2, String value2) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put(field1, value1);
        m.put(field2, value2);
        return new Clause(m);
    }

    private static void addOne(List<Clause> out, String field, String... values) {
        for (String v : values) {
            if (v != null && !v.isEmpty()) out.add(one(field, v));
        }
    }

    private static void addAnd(List<Clause> out, String field1, String value1,
                               String field2, String... values) {
        for (String v : values) {
            if (v != null && !v.isEmpty()) out.add(and(field1, value1, field2, v));
        }
    }

    private static Channel ch(String id, String label, String category, List<Clause> clauses) {
        return new Channel(id, label, category, clauses);
    }

    private static List<Channel> build() {
        List<Channel> list = new ArrayList<>();

        // ==================== 题材向 ====================
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "玄幻", "奇幻", "魔幻");
            addOne(c, "background", "异界", "游戏世界");
            list.add(ch("fantasy", "玄幻奇幻", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "剧情", "反转");
            addOne(c, "setting", "反套路主角");
            list.add(ch("plot_twist", "反转", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "动作", "冒险");
            addOne(c, "setting", "拳击手");
            list.add(ch("action_adventure", "动作冒险", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "科幻");
            addOne(c, "background", "未来", "星际");
            list.add(ch("scifi_future", "科幻", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "爱情");
            addOne(c, "setting", "痴情");
            list.add(ch("romance", "爱情", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "家庭", "家族", "萌宝");
            addOne(c, "setting", "团宠", "神童");
            list.add(ch("family_baby", "家庭萌宝", "题材向", c));
        }
        {
            // 唯一保留的跨层 AND：爱情 + 古装背景。
            List<Clause> c = new ArrayList<>();
            addAnd(c, "theme", "爱情", "background", "古代", "架空", "多朝代");
            list.add(ch("costume_romance", "古装爱情", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "background", "职场", "商界");
            addAnd(c, "setting", "医生", "background", "现代");
            addAnd(c, "setting", "律师", "background", "现代");
            addAnd(c, "setting", "商界精英", "background", "现代");
            addAnd(c, "setting", "特工", "background", "现代");
            list.add(ch("urban_career", "都市职业", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "喜剧");
            addOne(c, "setting", "戏精", "作精", "古灵精怪");
            list.add(ch("comedy", "喜剧", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "萌宠", "锦鲤");
            list.add(ch("pet", "宠物", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "厨师", "厨娘");
            list.add(ch("food", "美食", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "战争", "灾难");
            addOne(c, "background", "乱世");
            list.add(ch("war_disaster", "战争灾难", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "志怪");
            addOne(c, "setting", "诡物", "神怪");
            list.add(ch("zhiguai", "志怪", "题材向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "惊悚", "恐怖");
            addOne(c, "setting", "变异体");
            list.add(ch("thriller_horror", "惊悚恐怖", "题材向", c));
        }

        // ==================== 人设向 ====================
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "小人物", "市井英雄", "逆境少年", "反套路主角", "灰姑娘", "落魄女主", "废柴");
            addOne(c, "theme", "成长");
            list.add(ch("comeback", "逆袭", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "甜妹", "宠妻", "宠夫", "欢喜冤家", "年龄差", "白月光");
            list.add(ch("sweet_love", "甜宠", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "大男主", "天之骄子", "热血硬汉", "无敌强者");
            list.add(ch("strong_male", "大男主", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "大女主", "商界女王", "直爽女主", "美强惨", "清冷女主");
            list.add(ch("strong_female", "大女主", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "悬疑");
            addOne(c, "setting", "法医", "仵作", "律师", "毒士");
            list.add(ch("mystery_detective", "悬疑探案", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "神女", "血脉错位", "天生灵骨", "银发", "天才", "神童");
            list.add(ch("gifted", "天赋异禀", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "强强联合", "商界精英", "业界精英", "天才", "心思缜密", "杀伐果断");
            list.add(ch("power_couple", "强强联合", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "高冷", "高冷克制", "外冷内热", "嘴硬心软", "反差萌", "反差强");
            list.add(ch("cold_contrast", "高冷反差", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "深藏不露", "传奇身份", "常胜", "无敌强者");
            list.add(ch("big_shot", "大佬", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "女帝", "将军", "书生", "毒士");
            list.add(ch("costume_politics", "古装权谋", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "大叔", "年龄差", "年上", "年下");
            list.add(ch("age_gap", "年龄差", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "侠客", "剑客", "刺客杀手", "武林高手");
            addOne(c, "background", "江湖");
            list.add(ch("wuxia", "侠客江湖", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "亲缘纠葛", "包租公", "毒舌", "群像");
            list.add(ch("slice_of_life", "生活", "人设向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "setting", "狼人", "异族", "骑士", "龙族", "变异体");
            list.add(ch("fantasy_races", "异族幻想", "人设向", c));
        }

        // ==================== 场景向 ====================
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "古装");
            addOne(c, "background", "古代", "架空", "多朝代");
            list.add(ch("ancient_world", "古代", "场景向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "都市");
            addOne(c, "background", "现代", "职场", "商界", "世家");
            list.add(ch("modern_urban", "现代", "场景向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "年代");
            list.add(ch("period_drama", "年代", "场景向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "theme", "青春");
            addOne(c, "background", "校园");
            addOne(c, "setting", "校园焦点", "乖乖女", "不羁少年");
            list.add(ch("youth_campus", "青春校园", "场景向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "background", "未来", "星际", "异界", "游戏世界");
            addOne(c, "theme", "科幻", "奇幻");
            list.add(ch("wild_imagination", "脑洞", "场景向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "background", "乡村");
            list.add(ch("countryside", "乡村", "场景向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "background", "星光");
            addOne(c, "theme", "综艺");
            addOne(c, "setting", "主播");
            list.add(ch("showbiz", "娱乐圈", "场景向", c));
        }
        {
            List<Clause> c = new ArrayList<>();
            addOne(c, "background", "民国");
            addOne(c, "setting", "少帅", "年代枭雄");
            list.add(ch("republic_era", "民国", "场景向", c));
        }
        {
            // 仅漫剧/AI 剧有这些背景标签；short_play 解析不到会整体隐藏。
            List<Clause> c = new ArrayList<>();
            addOne(c, "background", "废土", "极寒", "高温", "洪荒", "海洋");
            list.add(ch("post_apocalyptic", "末世废土", "场景向", c));
        }

        return list;
    }

    public static List<Channel> all() {
        return CHANNELS;
    }

    public static List<Resolved> resolveAll(JSONObject options) {
        Map<String, Map<String, String>> ids = new HashMap<>();
        JSONArray groups = options == null ? null : options.optJSONArray("groups");
        for (int i = 0; groups != null && i < groups.length(); i++) {
            JSONObject g = groups.optJSONObject(i);
            if (g == null) continue;
            String key = g.optString("key", "");
            JSONArray opts = g.optJSONArray("options");
            Map<String, String> byLabel = new HashMap<>();
            for (int j = 0; opts != null && j < opts.length(); j++) {
                JSONObject o = opts.optJSONObject(j);
                if (o == null) continue;
                String id = o.optString("id", "");
                String label = o.optString("label", "");
                if (!id.isEmpty() && !label.isEmpty()) byLabel.put(label, id);
            }
            ids.put(key, byLabel);
        }

        List<Resolved> out = new ArrayList<>();
        for (Channel c : CHANNELS) {
            if (c.clauses.size() > MAX_CLAUSES) {
                Log.w(TAG, "channel " + c.id + " has " + c.clauses.size() + " clauses, skipped");
                continue;
            }
            List<JSONObject> queries = new ArrayList<>();
            for (Clause clause : c.clauses) {
                JSONObject q = new JSONObject();
                boolean ok = true;
                try {
                    for (Map.Entry<String, String> e : clause.filters.entrySet()) {
                        Map<String, String> byLabel = ids.get(e.getKey());
                        if (byLabel == null) {
                            ok = false;
                            break;
                        }
                        String id = byLabel.get(e.getValue());
                        if (id == null || id.isEmpty()) {
                            ok = false;
                            break;
                        }
                        q.put(e.getKey(), id);
                    }
                } catch (Exception ignored) {
                    ok = false;
                }
                if (ok && q.length() > 0) queries.add(q);
            }
            if (!queries.isEmpty()) out.add(new Resolved(c, queries));
        }
        return out;
    }
}
