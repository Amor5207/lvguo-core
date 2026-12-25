package ink.pengfei.lvguo.ui.widget;

import ink.pengfei.lvguo.model.Series;
import ink.pengfei.lvguo.ui.IconView;
import ink.pengfei.lvguo.ui.RootActivity;

/** 首页为你推荐、榜单页、分类页卡片的统一菜单动作：播放 / 剧评。 */
public final class CardActions {
    private CardActions() {}

    public static void playAndReview(RootActivity host, PosterCard card, Series series) {
        if (host == null || card == null || series == null
                || series.seriesId == null || series.seriesId.isEmpty()) return;
        card.enableActions(
                PosterCard.action("播放", IconView.PLAY, () -> host.playSeries(series)),
                PosterCard.action("剧评", IconView.COMMENT,
                        () -> CommentsDialog.show(host, series.seriesId)));
    }
}
