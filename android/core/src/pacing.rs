//! Keeps the app's Web API calls under Spotify's rate limit, which counts
//! every call made with one Client ID over a rolling window of about 30
//! seconds. A burst over it earns a 429, and pressing on earns waits of
//! hours, so calls are paced, a 429 stops every call for a while, and the
//! same answer asked for twice at once is asked for once.

use std::collections::HashMap;
use std::sync::{Arc, Condvar, Mutex};
use std::time::{Duration, Instant};

/// Calls a second on average; enough for a screen, and long lists page at it.
const RATE: f64 = 2.0;
/// Calls that may go at once before the pace applies, so a screen opens fast.
const BURST: f64 = 10.0;
/// The longest every call waits after a 429. A longer Retry-After is the
/// endpoint's own wait, kept apart, while other endpoints carry on.
const MAX_BRAKE: Duration = Duration::from_secs(30);

pub struct Pacer {
    state: Mutex<PacerState>,
}

struct PacerState {
    tokens: f64,
    refilled: Instant,
    brake_until: Option<Instant>,
}

impl Default for Pacer {
    fn default() -> Self {
        Self {
            state: Mutex::new(PacerState { tokens: BURST, refilled: Instant::now(), brake_until: None }),
        }
    }
}

impl Pacer {
    /// How long a call must wait now: for the brake, then for its turn.
    /// Takes the turn when it is free, so a caller sleeps and asks again.
    fn wait_for_turn(&self, now: Instant) -> Option<Duration> {
        let mut state = self.state.lock().unwrap();
        if let Some(until) = state.brake_until {
            if until > now {
                return Some(until - now);
            }
            state.brake_until = None;
        }
        let elapsed = now.saturating_duration_since(state.refilled).as_secs_f64();
        state.tokens = (state.tokens + elapsed * RATE).min(BURST);
        state.refilled = now;
        if state.tokens >= 1.0 {
            state.tokens -= 1.0;
            None
        } else {
            Some(Duration::from_secs_f64((1.0 - state.tokens) / RATE))
        }
    }

    /// Waits until a call may go.
    pub async fn wait(&self) {
        while let Some(wait) = self.wait_for_turn(Instant::now()) {
            tokio::time::sleep(wait).await;
        }
    }

    /// Stops every call after a 429 for [`retry_after`], at most [`MAX_BRAKE`].
    pub fn brake(&self, retry_after: Duration) {
        let until = Instant::now() + retry_after.min(MAX_BRAKE);
        let mut state = self.state.lock().unwrap();
        state.brake_until = Some(state.brake_until.map_or(until, |current| current.max(until)));
        // The window that refused is full: start again from an empty bucket.
        state.tokens = 0.0;
    }

    pub fn braked(&self) -> bool {
        self.state.lock().unwrap().brake_until.is_some_and(|until| until > Instant::now())
    }
}

type Shared = Arc<(Mutex<Option<Result<String, String>>>, Condvar)>;

/// One call for the same URL at a time: a second caller waits for the
/// first's answer instead of asking Spotify again.
#[derive(Default)]
pub struct Coalescer {
    running: Mutex<HashMap<String, Shared>>,
}

impl Coalescer {
    pub fn run(&self, key: &str, call: impl FnOnce() -> anyhow::Result<String>) -> anyhow::Result<String> {
        let (shared, leader) = {
            let mut running = self.running.lock().unwrap();
            match running.get(key) {
                Some(shared) => (shared.clone(), false),
                None => {
                    let shared: Shared = Arc::default();
                    running.insert(key.to_string(), shared.clone());
                    (shared, true)
                }
            }
        };
        if leader {
            let outcome = call().map_err(|error| format!("{error:#}"));
            self.running.lock().unwrap().remove(key);
            let (slot, ready) = &*shared;
            *slot.lock().unwrap() = Some(outcome.clone());
            ready.notify_all();
            return outcome.map_err(anyhow::Error::msg);
        }
        let (slot, ready) = &*shared;
        let mut answer = slot.lock().unwrap();
        while answer.is_none() {
            answer = ready.wait(answer).unwrap();
        }
        answer.clone().unwrap().map_err(anyhow::Error::msg)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn a_burst_goes_then_calls_wait_their_turn() {
        let pacer = Pacer::default();
        let now = Instant::now();
        for _ in 0..BURST as usize {
            assert_eq!(pacer.wait_for_turn(now), None);
        }
        let wait = pacer.wait_for_turn(now).unwrap();
        assert!(wait <= Duration::from_secs_f64(1.0 / RATE) + Duration::from_millis(1));
        assert_eq!(pacer.wait_for_turn(now + Duration::from_secs(1)), None);
    }

    #[test]
    fn a_429_stops_every_call_for_a_while_but_not_for_hours() {
        let pacer = Pacer::default();
        pacer.brake(Duration::from_secs(12_714));
        assert!(pacer.braked());
        let wait = pacer.wait_for_turn(Instant::now()).unwrap();
        assert!(wait <= MAX_BRAKE && wait > Duration::from_secs(25));
    }

    #[test]
    fn the_same_call_at_once_goes_once() {
        let coalescer = Arc::new(Coalescer::default());
        let calls = Arc::new(std::sync::atomic::AtomicUsize::new(0));
        let threads: Vec<_> = (0..4)
            .map(|_| {
                let (coalescer, calls) = (coalescer.clone(), calls.clone());
                std::thread::spawn(move || {
                    coalescer.run("u", || {
                        calls.fetch_add(1, std::sync::atomic::Ordering::SeqCst);
                        std::thread::sleep(Duration::from_millis(200));
                        Ok("answer".into())
                    })
                })
            })
            .collect();
        for thread in threads {
            assert_eq!(thread.join().unwrap().unwrap(), "answer");
        }
        assert!(calls.load(std::sync::atomic::Ordering::SeqCst) < 4);
    }
}
