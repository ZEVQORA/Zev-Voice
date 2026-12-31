//! Speech this computer heard by itself, in seconds. It is the user's own time like any other: it comes off at once, also
//! without the internet, and the server is told how much it was when it is asked the next time. Numbers only. Same as
//! Minutes.java and Minutes.swift; shared/minutes.tsv.

use crate::mic::RATE;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};

/// The same numbers as app/plans.py.
const DAY: i64 = 60;
fn of(plan: &str) -> i64 {
    match plan {
        "pro" => 32_400,
        "plus" => 7_200,
        _ => 900,
    }
}

/// Today in Ulaanbaatar, as days since 1970.
pub fn now() -> i64 {
    day_of(std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0, |t| t.as_secs() as i64))
}
fn day_of(unix: i64) -> i64 {
    (unix + 8 * 3600).div_euclid(86_400)
}
/// Year, month and day of it (Howard Hinnant's civil_from_days).
fn date(day: i64) -> (i64, i64, i64) {
    let z = day + 719_468;
    let (era, doe) = (z.div_euclid(146_097), z.rem_euclid(146_097));
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    (yoe + era * 400 + i64::from(m <= 2), m, doy - (153 * mp + 2) / 5 + 1)
}

/// What the server last said, and on which day.
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
struct Said {
    plan: String,
    left: i64,
    today: i64,
    day: i64,
    resets: String,
    /// When a paid plan ends, unix seconds. 0: it has no end, or nobody said.
    until: i64,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
#[serde(default)]
pub struct Minutes {
    month: i64,
    used: i64,
    owed: i64,
    day: i64,
    today: i64,
    late: i64,
    said: Option<Said>,
}

impl Minutes {
    /// A new month or day begins with nothing. A clock that was set back changes nothing.
    fn turn(&mut self, now: i64) {
        let (y, m, _) = date(now);
        if y * 100 + m > self.month {
            (self.month, self.used, self.owed) = (y * 100 + m, 0, 0);
        }
        if now > self.day {
            (self.day, self.today, self.late) = (now, 0, 0);
        }
    }
    pub fn heard(&mut self, now: i64, seconds: i64) {
        self.turn(now);
        self.used += seconds;
        self.owed += seconds;
        self.today += seconds;
        self.late += seconds;
    }
    pub fn told(&mut self, now: i64, seconds: i64) {
        self.turn(now);
        self.owed = (self.owed - seconds).max(0);
        self.late = (self.late - seconds).max(0);
    }
    pub fn owed(&mut self, now: i64) -> i64 {
        self.turn(now);
        self.owed
    }
    /// `usage` of any answer. `until` stands only in some of them.
    pub fn said(&mut self, now: i64, usage: &Value, until: Option<i64>) {
        let (Some(plan), Some(left), Some(resets)) = (usage["plan"].as_str(), usage["left_seconds"].as_f64(), usage["resets"].as_str()) else { return };
        let until = until.or(self.said.as_ref().filter(|s| s.plan == plan).map(|s| s.until)).unwrap_or(0);
        self.said = Some(Said { plan: plan.into(), left: left as i64, today: usage["today_seconds"].as_f64().unwrap_or(0.0) as i64, day: now, resets: resets.into(), until });
    }
    /// Signed out: what the server said was about somebody. What was heard here still counts.
    pub fn leave(&mut self) {
        self.said = None;
    }

    fn over(&self, now: i64) -> bool {
        self.said.as_ref().is_some_and(|s| s.until > 0 && day_of(s.until) < now)
    }
    /// What the server said is still true: the month goes on and so does the plan.
    fn stands(&self, now: i64) -> Option<&Said> {
        let (y, m, d) = date(now);
        self.said.as_ref().filter(|s| !self.over(now) && format!("{y:04}-{m:02}-{d:02}") < s.resets)
    }
    pub fn left(&mut self, now: i64) -> i64 {
        self.turn(now);
        let plan = self.said.as_ref().filter(|_| !self.over(now)).map_or("free", |s| &s.plan);
        self.stands(now).map_or(of(plan) - self.used, |s| s.left - self.owed).max(0)
    }
    pub fn today(&mut self, now: i64) -> i64 {
        self.turn(now);
        self.stands(now).filter(|s| s.day == now).map_or(DAY - self.today, |s| s.today - self.late).max(0)
    }
    /// The last words go in whole, even when they are longer than what is left, as on the server.
    pub fn room(&mut self, now: i64) -> bool {
        self.left(now) > 0 || self.today(now) > 0
    }
    /// What the window shows: the server's own answer, less what it does not know yet.
    pub fn shown(&mut self, now: i64, mut usage: Value) -> Value {
        let (left, before) = (self.left(now), usage["left_seconds"].as_f64().unwrap_or(0.0));
        if before > 0.0 {
            let share = usage["share"].as_f64().unwrap_or(0.0);
            usage["share"] = json!(if left == 0 { 1.0 } else { 1.0 - (1.0 - share) * (left as f64 / before).min(1.0) });
        }
        usage["left_seconds"] = json!(left);
        usage["today_seconds"] = json!(self.today(now));
        usage
    }
}

/// Seconds of a sound without the silence around it, as the server counts.
pub fn of_sound(sound: &[f32]) -> i64 {
    let loud = |v: &f32| v.abs() >= 0.01;
    let Some(from) = sound.iter().position(loud) else { return 0 };
    let to = sound.iter().rposition(loud).map_or(sound.len(), |n| n + 1);
    (((to - from) as f32 / RATE as f32).round() as i64).max(1)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn day(iso: &str) -> i64 {
        let want: Vec<i64> = iso.split('-').map(|n| n.parse().unwrap()).collect();
        (20_000..22_000).find(|d| date(*d) == (want[0], want[1], want[2])).unwrap()
    }

    #[test]
    fn the_same_as_on_the_phones() {
        let mut n = 0;
        for line in include_str!("../../shared/minutes.tsv").lines().filter(|l| !l.is_empty() && !l.starts_with('#')) {
            let c: Vec<&str> = line.split('\t').collect();
            let (now, mut m) = (day(c[0]), Minutes::default());
            for e in c[2].split_whitespace() {
                let (at, s) = (day(&e[..10]), e[11..].parse().unwrap());
                if e.as_bytes()[10] == b'+' { m.heard(at, s) } else { m.told(at, s) }
                m = serde_json::from_str(&serde_json::to_string(&m).unwrap()).unwrap();
            }
            if c[1] != "-" {
                let s: Vec<&str> = c[1].split(',').collect();
                let until = (s[5] != "-").then(|| day(s[5]) * 86_400 + 4 * 3600);
                m.said(day(s[3]), &json!({"plan": s[0], "left_seconds": s[1].parse::<i64>().unwrap(), "today_seconds": s[2].parse::<i64>().unwrap(), "resets": s[4]}), until);
            }
            let got = (m.left(now), m.today(now), m.owed(now));
            assert_eq!(got, (c[3].parse().unwrap(), c[4].parse().unwrap(), c[5].parse().unwrap()), "{line}");
            assert_eq!(m.room(now), got.0 > 0 || got.1 > 0);
            n += 1;
        }
        assert!(n > 15, "{n}");
    }

    #[test]
    fn what_is_shown_and_what_a_sound_costs() {
        let now = day("2026-12-10");
        let usage = json!({"plan": "plus", "share": 0.5, "left_seconds": 3600, "today_seconds": 60, "resets": "2027-01-01", "zev": true});
        let mut m = Minutes::default();
        m.said(now, &usage, Some(4_000_000_000));
        m.said(now, &usage, None);
        assert_eq!(m.said.as_ref().unwrap().until, 4_000_000_000, "an answer that does not say it changes nothing");
        m.heard(now, 1800);
        assert_eq!(m.shown(now, usage.clone()), json!({"plan": "plus", "share": 0.75, "left_seconds": 1800, "today_seconds": 0, "resets": "2027-01-01", "zev": true}));
        m.heard(now, 1800);
        assert_eq!(m.shown(now, usage)["share"], json!(1.0));
        assert!(!m.room(now));
        m.leave();
        assert_eq!(m.left(now), 0, "signing out does not give the time back");
        let mut sound = vec![0.0; RATE as usize * 3];
        assert_eq!(of_sound(&sound), 0);
        sound.extend(vec![0.2; RATE as usize * 5]);
        sound.extend(vec![0.0; RATE as usize * 3]);
        assert_eq!((of_sound(&sound), of_sound(&[0.5; 10])), (5, 1));
    }
}
