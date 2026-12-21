mod bookmarks;
mod tools;
pub mod buffer;
pub mod document;
mod handles;
mod highlight;
pub mod io;
pub mod jni_api;
pub mod markdown;
pub mod search;
pub mod syntax;
pub mod undo;

pub fn get_core_version() -> &'static str {
    "0.1.0"
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn test_core_version() {
        assert_eq!(get_core_version(), "0.1.0");
    }
}
