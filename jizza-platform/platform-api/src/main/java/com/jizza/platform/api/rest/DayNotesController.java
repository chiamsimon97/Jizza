package com.jizza.platform.api.rest;

import com.jizza.engine.api.error.ValidationException;
import com.jizza.engine.api.memory.DayNotes;
import com.jizza.engine.api.util.AuthenticatedOnly;
import com.jizza.engine.security.session.CurrentUser;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** G7: the Memory page's Days, one diary entry per day. */
@RestController
@AuthenticatedOnly
@RequestMapping("/api/memory/days")
public class DayNotesController {

  public record EditInput(String text) {}

  private final DayNotes days;

  public DayNotesController(DayNotes days) {
    this.days = days;
  }

  @GetMapping
  public List<DayNotes.DayNote> list(@RequestParam(defaultValue = "60") int limit) {
    return days.list(CurrentUser.userId(), limit);
  }

  @PatchMapping("/{id}")
  public DayNotes.DayNote edit(@PathVariable UUID id, @RequestBody EditInput input) {
    return days.edit(CurrentUser.userId(), id, input == null ? null : input.text());
  }

  @DeleteMapping("/{id}")
  public void delete(@PathVariable UUID id) {
    days.delete(CurrentUser.userId(), id);
  }

  /** Writes one day's entry now (today so far, by default). */
  @PostMapping("/write")
  public Map<String, Object> write(@RequestParam(required = false) String day) {
    LocalDate date;
    try {
      date = day == null || day.isBlank() ? LocalDate.now() : LocalDate.parse(day);
    } catch (DateTimeParseException e) {
      throw new ValidationException("Give the day as YYYY-MM-DD");
    }
    if (date.isAfter(LocalDate.now().plusDays(1))) throw new ValidationException("That day hasn't happened yet");
    return java.util.Collections.singletonMap("day", days.write(CurrentUser.userId(), date));
  }
}
