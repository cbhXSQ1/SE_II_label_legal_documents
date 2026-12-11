package com.seii.legal.function.dto.teacher;

import com.seii.legal.data.entity.Question;
import java.util.List;

/**
 * 针对性练习读模型。basis 明确说明推荐依据，threshold 为当前薄弱阈值。
 * points 为空表示本班没有薄弱知识点，页面应禁用发布。
 */
public record TargetedView(
        List<TargetedPointView> points,
        List<Question> questions,
        int threshold,
        String basis
) {
}
