use std::fmt;

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum ManifestError {
    /// The document did not parse.
    Json(String),
    /// The document parsed but something we need is absent.
    Missing(&'static str),
    /// The document is shaped in a way this crate does not handle.
    Unsupported(String),
}

impl fmt::Display for ManifestError {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            ManifestError::Json(message) => write!(f, "invalid JSON: {message}"),
            ManifestError::Missing(field) => write!(f, "missing field: {field}"),
            ManifestError::Unsupported(what) => write!(f, "unsupported: {what}"),
        }
    }
}

impl std::error::Error for ManifestError {}

impl From<serde_json::Error> for ManifestError {
    fn from(error: serde_json::Error) -> Self {
        ManifestError::Json(error.to_string())
    }
}

pub type Result<T> = std::result::Result<T, ManifestError>;
