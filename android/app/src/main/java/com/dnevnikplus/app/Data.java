package com.dnevnikplus.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Разбор кэшированных ответов API в удобные модели. Парсеры максимально терпимы к вариантам полей. */
public class Data {
    public static class Mark {
        public String id = "", value = "", date = "", subject = "", type = "", lessonId = "", workId = "";
        public int num = 0;
        public boolean avg = true;
    }

    public static class Hw {
        public String id = "", text = "", subject = "", due = "", lessonDate = "", lessonId = "";
        public boolean done;
    }

    public static class Lesson {
        public String id = "", date = "", subject = "", hours = "", room = "", teacher = "", topic = "", status = "", note = "";
        public int num, startMin = -1, endMin = -1;
        public boolean cancelled;
        public List<Hw> hw = new ArrayList<>();
        public List<Mark> marks = new ArrayList<>();
        public List<String> works = new ArrayList<>();
    }

    public Map<String, List<Lesson>> byDate = new TreeMap<>();
    public List<Mark> marks = new ArrayList<>();
    public List<Hw> homework = new ArrayList<>();
    /** Итог за текущий период по предметам (ключ — название предмета в нижнем регистре). */
    public Map<String, JSONObject> period = new HashMap<>();
    public String periodName = "";
    /** Пометки на весь день (карантин, каникулы…), ключ — дата yyyy-MM-dd. */
    public Map<String, String> dayNotes = new HashMap<>();

    public String dayNote(LocalDate d) {
        String n = dayNotes.get(d.toString());
        return n == null ? "" : n;
    }

    public JSONObject periodFor(String subject) {
        return subject == null ? null : period.get(subject.toLowerCase().trim());
    }

    /** Итоговая оценка за период с сайта/сервера или "" если её ещё нет. */
    public String finalMark(String subject) {
        JSONObject o = periodFor(subject);
        return o == null ? "" : o.optString("final", "");
    }

    public List<Lesson> day(LocalDate d) {
        List<Lesson> l = byDate.get(d.toString());
        return l == null ? new ArrayList<Lesson>() : l;
    }

    static String first10(String s) {
        if (s == null) return "";
        return s.length() >= 10 ? s.substring(0, 10) : s;
    }

    static final Pattern HOURS = Pattern.compile("(\\d{1,2})[:.](\\d{2})\\D+(\\d{1,2})[:.](\\d{2})");

    public static Data load(Context c) {
        Data d = new Data();
        Set<String> done = Store.doneSet(c);

        Map<String, String> subj = new HashMap<>();
        Map<String, String> wtypes = new HashMap<>();
        Map<String, String> persons = new HashMap<>();
        Map<String, JSONObject> works = new HashMap<>();
        Set<String> hwIds = new HashSet<>();
        Map<String, String> lessonSubj = new HashMap<>();
        List<JSONObject> rawLessons = new ArrayList<>();
        List<String> rawLessonDates = new ArrayList<>();
        Map<String, JSONObject> rawMarks = new LinkedHashMap<>();

        List<String> sources = new ArrayList<>();
        for (String k : Store.weekKeys(c)) sources.add(Store.get(c, k));
        String marksJson = Store.get(c, "marks");

        for (int pass = 0; pass < 2; pass++) {
            List<String> list = pass == 0 ? sources : Collections.singletonList(marksJson);
            for (String json : list) {
                if (json == null || json.isEmpty()) continue;
                try {
                    String t = json.trim();
                    if (t.startsWith("[")) {
                        JSONArray a = new JSONArray(t);
                        for (int i = 0; i < a.length(); i++) addMark(rawMarks, a.optJSONObject(i));
                        continue;
                    }
                    JSONObject root = new JSONObject(t);
                    JSONArray days = root.optJSONArray("days");
                    if (days != null) {
                        for (int i = 0; i < days.length(); i++) {
                            JSONObject day = days.optJSONObject(i);
                            if (day == null) continue;
                            String dn = day.optString("dayNote", "");
                            if (pass == 0 && !dn.isEmpty() && !"null".equals(dn)) d.dayNotes.put(first10(day.optString("date", "")), dn);
                            absorb(day, first10(day.optString("date", "")), pass == 0, subj, wtypes, persons, works,
                                    hwIds, lessonSubj, rawLessons, rawLessonDates, rawMarks);
                        }
                    } else {
                        absorb(root, "", false, subj, wtypes, persons, works, hwIds, lessonSubj, rawLessons,
                                rawLessonDates, rawMarks);
                    }
                } catch (Exception ignored) {
                    // повреждённый кусок кэша не должен ломать всё остальное
                }
            }
        }

        // Оценки
        Set<String> seenMarks = new HashSet<>();
        for (JSONObject m : rawMarks.values()) {
            Mark mk = new Mark();
            mk.id = Sync.idOf(m, "id");
            mk.value = m.optString("value", "");
            if (mk.value.isEmpty() || "null".equals(mk.value)) mk.value = m.optString("textValue", "");
            if ("null".equals(mk.value)) mk.value = "";
            mk.date = first10(m.optString("date", ""));
            mk.lessonId = Sync.idOf(m, "lesson");
            mk.workId = Sync.idOf(m, "work");
            mk.avg = m.optBoolean("use_avg_calc", true);
            for (int i = 0; i < mk.value.length(); i++) {
                char ch = mk.value.charAt(i);
                if (ch >= '1' && ch <= '5') {
                    mk.num = ch - '0';
                    break;
                }
            }
            JSONObject w = works.get(mk.workId);
            String sid = "";
            if (w != null) {
                sid = Sync.idOf(w, "subjectId");
                String wt = Sync.idOf(w, "workType");
                mk.type = wtypes.containsKey(wt) ? wtypes.get(wt) : "";
                if (mk.type.isEmpty()) mk.type = w.optString("type", "");
            }
            if ((sid.isEmpty() || !subj.containsKey(sid)) && lessonSubj.containsKey(mk.lessonId)) {
                sid = lessonSubj.get(mk.lessonId);
            }
            if (mk.type.isEmpty()) {
                String wt = Sync.idOf(m, "workType");
                if (wtypes.containsKey(wt)) mk.type = wtypes.get(wt);
            }
            mk.subject = subj.containsKey(sid) ? subj.get(sid) : "Предмет";
            if (mk.value.isEmpty()) continue;
            if (mk.id.isEmpty() || seenMarks.add(mk.id)) d.marks.add(mk);
        }
        Collections.sort(d.marks, (a, b) -> b.date.compareTo(a.date));

        // Домашние задания
        Map<String, Hw> hwByWork = new LinkedHashMap<>();
        for (Map.Entry<String, JSONObject> e : works.entrySet()) {
            JSONObject w = e.getValue();
            String type = w.optString("type", "").toLowerCase();
            boolean isHw = hwIds.contains(e.getKey()) || type.contains("home");
            if (!isHw) continue;
            Hw h = new Hw();
            h.id = e.getKey();
            h.text = clean(w.optString("text", ""));
            h.lessonId = Sync.idOf(w, "lesson");
            h.subject = subj.containsKey(Sync.idOf(w, "subjectId")) ? subj.get(Sync.idOf(w, "subjectId")) : "";
            h.due = first10(w.optString("targetDate", ""));
            h.lessonDate = first10(w.optString("sentDate", ""));
            boolean taskDone = false;
            JSONArray tasks = w.optJSONArray("tasks");
            for (int i = 0; tasks != null && i < tasks.length(); i++) {
                JSONObject tk = tasks.optJSONObject(i);
                if (tk == null) continue;
                String st = tk.optString("status", "").toLowerCase();
                if (st.contains("complet") || st.contains("done") || st.contains("check")) taskDone = true;
            }
            h.done = taskDone || done.contains(h.id);
            hwByWork.put(h.id, h);
        }

        // Уроки
        Map<String, Lesson> seen = new LinkedHashMap<>();
        for (int i = 0; i < rawLessons.size(); i++) {
            JSONObject l = rawLessons.get(i);
            Lesson ls = new Lesson();
            ls.id = Sync.idOf(l, "id");
            if (seen.containsKey(ls.id) && !ls.id.isEmpty()) continue;
            ls.date = first10(l.optString("date", ""));
            if (ls.date.isEmpty()) ls.date = rawLessonDates.get(i);
            if (ls.date.isEmpty()) continue;
            ls.num = l.optInt("number", 0);
            String sid = Sync.idOf(l, "subjectId");
            String title = clean(l.optString("title", ""));
            ls.subject = subj.containsKey(sid) ? subj.get(sid) : (title.isEmpty() ? "Урок" : title);
            if (!title.isEmpty() && !title.equalsIgnoreCase(ls.subject)) ls.topic = title;
            ls.hours = clean(l.optString("hours", ""));
            Matcher hm = HOURS.matcher(ls.hours);
            if (hm.find()) {
                ls.startMin = Integer.parseInt(hm.group(1)) * 60 + Integer.parseInt(hm.group(2));
                ls.endMin = Integer.parseInt(hm.group(3)) * 60 + Integer.parseInt(hm.group(4));
                ls.hours = hm.group(1) + ":" + hm.group(2) + "–" + hm.group(3) + ":" + hm.group(4);
            }
            String place = clean(l.optString("place", ""));
            String building = clean(l.optString("building", ""));
            String floor = clean(l.optString("floor", ""));
            StringBuilder room = new StringBuilder(place);
            if (room.length() == 0 && !building.isEmpty()) room.append(building);
            ls.room = room.toString();
            if (!floor.isEmpty() && !ls.room.isEmpty()) ls.room += " (" + floor + " эт.)";
            ls.status = l.optString("status", "");
            String stl = ls.status.toLowerCase();
            ls.cancelled = stl.contains("cancel") || stl.contains("отмен");
            ls.note = clean(l.optString("note", ""));
            if (ls.note.equalsIgnoreCase("Карантин")) ls.cancelled = true;

            JSONArray tchs = l.optJSONArray("teachers");
            List<String> names = new ArrayList<>();
            for (int k = 0; tchs != null && k < tchs.length(); k++) {
                String nm = persons.get(String.valueOf(tchs.opt(k)));
                if (nm != null && !names.contains(nm)) names.add(nm);
            }
            ls.teacher = String.join(", ", names);

            for (Hw h : hwByWork.values()) {
                if (h.lessonId.equals(ls.id) && !ls.id.isEmpty()) {
                    if (h.subject.isEmpty()) h.subject = ls.subject;
                    if (h.lessonDate.isEmpty()) h.lessonDate = ls.date;
                    ls.hw.add(h);
                }
            }
            for (Map.Entry<String, JSONObject> e : works.entrySet()) {
                JSONObject w = e.getValue();
                if (hwByWork.containsKey(e.getKey())) continue;
                if (!Sync.idOf(w, "lesson").equals(ls.id) || ls.id.isEmpty()) continue;
                String wt = wtypes.get(Sync.idOf(w, "workType"));
                if (wt != null && w.optInt("markCount", 0) > 0 && !ls.works.contains(wt)) ls.works.add(wt);
            }
            for (Mark mk : d.marks) {
                if (!ls.id.isEmpty() && mk.lessonId.equals(ls.id)) ls.marks.add(mk);
            }
            if (!ls.id.isEmpty()) seen.put(ls.id, ls);
            else seen.put("x" + i, ls);
        }
        for (Lesson ls : seen.values()) {
            List<Lesson> l = d.byDate.get(ls.date);
            if (l == null) {
                l = new ArrayList<>();
                d.byDate.put(ls.date, l);
            }
            l.add(ls);
        }
        for (List<Lesson> l : d.byDate.values()) {
            Collections.sort(l, (a, b) -> {
                if (a.num != b.num) return Integer.compare(a.num, b.num);
                return Integer.compare(a.startMin, b.startMin);
            });
        }

        // Учитель по предмету (если в самом уроке его нет)
        try {
            String st = Store.get(c, "subjectTeachers");
            if (!st.isEmpty()) {
                JSONObject map = new JSONObject(st);
                for (List<Lesson> l : d.byDate.values()) {
                    for (Lesson ls : l) {
                        if (ls.teacher.isEmpty()) ls.teacher = map.optString(ls.subject.toLowerCase().trim(), "");
                    }
                }
            }
        } catch (Exception ignored) {
        }
        // Итоги за период
        try {
            String pm = Store.get(c, "periodMarks");
            if (!pm.isEmpty()) {
                JSONObject o = new JSONObject(pm);
                java.util.Iterator<String> it = o.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    if (k.startsWith("_")) continue;
                    JSONObject v = o.optJSONObject(k);
                    if (v != null) d.period.put(k, v);
                }
                d.periodName = o.optString("_period", "");
            }
        } catch (Exception ignored) {
        }

        // Заполняем недостающие поля у ДЗ и сортируем
        for (Hw h : hwByWork.values()) {
            if (h.due.isEmpty()) h.due = h.lessonDate;
            if (h.subject.isEmpty()) h.subject = "Предмет";
            if (h.text.isEmpty()) continue;
            d.homework.add(h);
        }
        Collections.sort(d.homework, (a, b) -> a.due.compareTo(b.due));
        return d;
    }

    static String clean(String s) {
        if (s == null || "null".equals(s)) return "";
        return s.replace("\r", "").trim();
    }

    static void addMark(Map<String, JSONObject> rawMarks, JSONObject m) {
        if (m == null) return;
        String id = Sync.idOf(m, "id");
        if (id.isEmpty()) id = "m" + rawMarks.size();
        rawMarks.put(id, m);
    }

    @SuppressWarnings("ConstantConditions")
    static void absorb(JSONObject o, String dayDate, boolean addLessons, Map<String, String> subj,
                       Map<String, String> wtypes, Map<String, String> persons, Map<String, JSONObject> works,
                       Set<String> hwIds, Map<String, String> lessonSubj, List<JSONObject> rawLessons,
                       List<String> rawLessonDates, Map<String, JSONObject> rawMarks) {
        JSONArray a = o.optJSONArray("subjects");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject s = a.optJSONObject(i);
            if (s != null) subj.put(Sync.idOf(s, "id"), s.optString("name", ""));
        }
        a = o.optJSONArray("workTypes");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject s = a.optJSONObject(i);
            if (s == null) continue;
            String nm = s.optString("name", "");
            if (nm.isEmpty()) nm = s.optString("kind", s.optString("abbreviation", ""));
            wtypes.put(Sync.idOf(s, "id"), nm);
        }
        a = o.optJSONArray("teachers");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject t = a.optJSONObject(i);
            if (t == null) continue;
            JSONObject p = t.optJSONObject("person");
            if (p == null) p = t;
            String id = Sync.idOf(p, "id");
            if (id.isEmpty()) id = Sync.idOf(t, "personId");
            String nm = Sync.personName(p);
            if (!id.isEmpty() && !nm.isEmpty()) persons.put(id, nm);
        }
        a = o.optJSONArray("works");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject w = a.optJSONObject(i);
            if (w != null) works.put(Sync.idOf(w, "id"), w);
        }
        a = o.optJSONArray("homeworks");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject w = a.optJSONObject(i);
            if (w == null) continue;
            String id = Sync.idOf(w, "id");
            works.put(id, w);
            hwIds.add(id);
        }
        a = o.optJSONArray("marks");
        for (int i = 0; a != null && i < a.length(); i++) addMark(rawMarks, a.optJSONObject(i));
        a = o.optJSONArray("lessons");
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject l = a.optJSONObject(i);
            if (l == null) continue;
            lessonSubj.put(Sync.idOf(l, "id"), Sync.idOf(l, "subjectId"));
            if (addLessons) {
                rawLessons.add(l);
                rawLessonDates.add(dayDate);
            }
        }
    }
}
