package com.jizza.platform.usecase.cato.home;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Months covered by a set of date ranges, with overlaps counted once (two jobs from Jun to Dec
 * 2022 are six months, not twelve). Both ends are included; an open end is this month.
 */
public final class MonthRanges {

  public record Range(YearMonth from, YearMonth to) {}

  private MonthRanges() {}

  /** "2020-01-01" and null (still open) as a range up to {@code now}; null when there is no start. */
  public static Range of(String startMonth, String endMonth, YearMonth now) {
    if (startMonth == null || startMonth.isBlank()) return null;
    YearMonth from = YearMonth.parse(startMonth.substring(0, 7));
    YearMonth to = endMonth == null || endMonth.isBlank() ? now : YearMonth.parse(endMonth.substring(0, 7));
    if (to.isAfter(now)) to = now;
    if (to.isBefore(from)) return null;
    return new Range(from, to);
  }

  public static int months(List<Range> ranges) {
    List<Range> sorted = new ArrayList<>(ranges.stream().filter(r -> r != null).toList());
    sorted.sort(Comparator.comparing(Range::from));
    int total = 0;
    YearMonth curFrom = null;
    YearMonth curTo = null;
    for (Range r : sorted) {
      if (curTo != null && !r.from().isAfter(curTo)) {
        if (r.to().isAfter(curTo)) curTo = r.to();
        continue;
      }
      if (curFrom != null) total += span(curFrom, curTo);
      curFrom = r.from();
      curTo = r.to();
    }
    if (curFrom != null) total += span(curFrom, curTo);
    return total;
  }

  private static int span(YearMonth from, YearMonth to) {
    return (int) (from.until(to, java.time.temporal.ChronoUnit.MONTHS) + 1);
  }
}
