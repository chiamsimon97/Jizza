-- Recorder Phase 3: a recording draft can be made from a file (a Jizza recording file or a Chrome
-- DevTools Recorder recording) instead of a browser. It has no device, and keeps where it came
-- from and what the file had that was not imported, shown in review. No step contents here.
alter table web_recordings add column imported text;
