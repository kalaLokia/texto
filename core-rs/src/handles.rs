//! The registry owns one reference per open document. JNI calls acquire their
//! own reference before locking, so closing never waits for readers or writers.
use crate::document::Document;
use std::collections::HashMap;
use std::sync::{Arc, LazyLock, Mutex, RwLock};

pub struct Entry {
    pub syntax_epoch: std::sync::atomic::AtomicI64,
    pub cancelled: std::sync::atomic::AtomicBool,
    pub document: RwLock<Document>,
    save_gate: Mutex<()>,
}

impl Entry {
    // A save must not hold the text lock during I/O, but a second writer
    // must not truncate the same file while the first snapshot is in flight.
    pub fn save(&self, target: Option<&std::path::Path>) -> Result<bool, String> {
        let Ok(_saving) = self.save_gate.try_lock() else {
            return Ok(false);
        };
        let snapshot = self
            .document
            .read()
            .map_err(|_| "Document lock poisoned")?
            .snapshot();
        let path = snapshot.save(target).map_err(|e| e.to_string())?;
        let mut doc = self
            .document
            .write()
            .map_err(|_| "Document lock poisoned")?;
        Ok(doc.finish_save(&snapshot, path))
    }
}

#[derive(Default)]
struct Registry {
    last_id: i64,
    documents: HashMap<i64, Arc<Entry>>,
}

static REGISTRY: LazyLock<Mutex<Registry>> = LazyLock::new(Default::default);

pub fn register(doc: Document) -> i64 {
    let entry = Arc::new(Entry {
        document: RwLock::new(doc),
        syntax_epoch: Default::default(),
        cancelled: Default::default(),
        save_gate: Mutex::new(()),
    });
    let mut registry = REGISTRY.lock().unwrap();
    let id = registry
        .last_id
        .checked_add(1)
        .expect("document IDs exhausted");
    registry.last_id = id;
    registry.documents.insert(id, entry);
    id
}

pub fn acquire(id: i64) -> Result<Arc<Entry>, String> {
    REGISTRY
        .lock()
        .unwrap()
        .documents
        .get(&id)
        .cloned()
        .ok_or_else(|| "Invalid or closed document handle".to_owned())
}

pub fn close(id: i64) {
    // Release the registry before potentially dropping a large document.
    let removed = REGISTRY.lock().unwrap().documents.remove(&id);
    if let Some(entry) = removed {
        entry
            .syntax_epoch
            .fetch_add(1, std::sync::atomic::Ordering::Relaxed);
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::sync::mpsc;

    #[test]
    fn competing_save_is_rejected_without_blocking_edits() {
        let id = register(Document::new_empty());
        let entry = acquire(id).unwrap();
        let _saving = entry.save_gate.lock().unwrap();
        assert!(!entry.save(None).unwrap());
        assert!(entry.document.try_write().is_ok());
        close(id);
    }

    #[test]
    fn close_revokes_new_calls_without_invalidating_in_flight_calls() {
        let id = register(Document::from_text("before"));
        let weak = Arc::downgrade(&acquire(id).unwrap());
        let (started, ready) = mpsc::channel();
        let (resume, paused) = mpsc::channel();
        let worker = std::thread::spawn(move || {
            let owned = acquire(id).unwrap();
            let snapshot = owned.document.read().unwrap().snapshot();
            started.send(()).unwrap();
            paused.recv().unwrap();
            assert_eq!(snapshot.rope, "before");
            assert_eq!(
                owned.document.read().unwrap().rope(),
                &ropey::Rope::from_str("before!")
            );
        });
        ready.recv().unwrap();
        acquire(id)
            .unwrap()
            .document
            .try_write()
            .unwrap()
            .insert_utf16(6, "!");
        close(id);
        close(id);
        let next = register(Document::new_empty());
        assert_ne!(id, next);
        assert!(acquire(id).is_err());
        assert!(acquire(0).is_err());
        assert!(weak.upgrade().is_some());
        resume.send(()).unwrap();
        worker.join().unwrap();
        assert!(weak.upgrade().is_none());
        close(next);
    }
}
