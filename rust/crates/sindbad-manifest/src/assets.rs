//! The asset index. Every object is stored under the first two characters of its
//! hash, which is also the URL path on Mojang's CDN.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct AssetObject {
    pub hash: String,
    pub size: u64,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct AssetIndexFile {
    #[serde(default)]
    pub objects: BTreeMap<String, AssetObject>,
    /// Old indexes are laid out as a plain directory tree instead of objects/.
    #[serde(default)]
    pub map_to_resources: bool,
    #[serde(default, rename = "virtual")]
    pub virtual_tree: bool,
}

impl AssetIndexFile {
    pub fn parse(json: &str) -> crate::Result<Self> {
        Ok(serde_json::from_str(json)?)
    }

    pub fn total_bytes(&self) -> u64 {
        self.objects.values().map(|object| object.size).sum()
    }

    pub fn len(&self) -> usize {
        self.objects.len()
    }

    pub fn is_empty(&self) -> bool {
        self.objects.is_empty()
    }
}

/// `objects/<first two hex chars>/<hash>`. A hash shorter than two characters is
/// not a hash, and returning `None` keeps a malformed index from creating files
/// outside the objects directory.
pub fn object_path(hash: &str) -> Option<String> {
    let hash = hash.trim();
    if hash.len() < 3 || !hash.chars().all(|c| c.is_ascii_hexdigit()) {
        return None;
    }
    Some(format!("objects/{}/{}", &hash[..2], hash))
}

#[cfg(test)]
mod tests {
    use super::*;

    const INDEX: &str = r#"{
      "objects": {
        "minecraft/sounds/ambient/cave/cave1.ogg": {"hash": "0f2c9b1e0b1d0a3a5c0e9f0d2a7b4c6d8e1f2a3b", "size": 12345},
        "icons/icon_16x16.png": {"hash": "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678", "size": 512}
      }
    }"#;

    #[test]
    fn the_index_parses_and_counts_its_objects() {
        let index = AssetIndexFile::parse(INDEX).unwrap();
        assert_eq!(index.len(), 2);
        assert_eq!(index.total_bytes(), 12857);
        assert_eq!(
            index.objects["icons/icon_16x16.png"].hash,
            "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678"
        );
    }

    #[test]
    fn object_paths_use_the_two_character_prefix() {
        assert_eq!(
            object_path("0f2c9b1e0b1d0a3a5c0e9f0d2a7b4c6d8e1f2a3b").unwrap(),
            "objects/0f/0f2c9b1e0b1d0a3a5c0e9f0d2a7b4c6d8e1f2a3b"
        );
    }

    #[test]
    fn malformed_hashes_are_refused() {
        assert!(object_path("").is_none());
        assert!(object_path("ab").is_none());
        assert!(object_path("../../etc/passwd").is_none());
    }
}
