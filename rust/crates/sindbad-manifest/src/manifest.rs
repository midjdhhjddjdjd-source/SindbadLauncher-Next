//! `version_manifest_v2.json`: the list of versions Mojang publishes.

use serde::{Deserialize, Deserializer, Serialize, Serializer};
use std::cmp::Ordering;

use crate::error::{ManifestError, Result};

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum VersionKind {
    Release,
    Snapshot,
    OldBeta,
    OldAlpha,
    Other(String),
}

impl Default for VersionKind {
    fn default() -> Self {
        Self::Release
    }
}

impl VersionKind {
    pub fn parse(value: &str) -> Self {
        match value {
            "release" => Self::Release,
            "snapshot" => Self::Snapshot,
            "old_beta" => Self::OldBeta,
            "old_alpha" => Self::OldAlpha,
            other => Self::Other(other.to_string()),
        }
    }

    pub fn as_str(&self) -> &str {
        match self {
            Self::Release => "release",
            Self::Snapshot => "snapshot",
            Self::OldBeta => "old_beta",
            Self::OldAlpha => "old_alpha",
            Self::Other(value) => value,
        }
    }

    pub fn is_release(&self) -> bool {
        matches!(self, Self::Release)
    }
}

impl Serialize for VersionKind {
    fn serialize<S: Serializer>(&self, serializer: S) -> std::result::Result<S::Ok, S::Error> {
        serializer.serialize_str(self.as_str())
    }
}

impl<'de> Deserialize<'de> for VersionKind {
    fn deserialize<D: Deserializer<'de>>(deserializer: D) -> std::result::Result<Self, D::Error> {
        let value = String::deserialize(deserializer)?;
        Ok(Self::parse(&value))
    }
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct LatestVersions {
    #[serde(default)]
    pub release: String,
    #[serde(default)]
    pub snapshot: String,
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct VersionEntry {
    pub id: String,
    #[serde(rename = "type", default = "default_kind")]
    pub kind: VersionKind,
    pub url: String,
    #[serde(default)]
    pub time: String,
    #[serde(rename = "releaseTime", default)]
    pub release_time: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sha1: Option<String>,
}

fn default_kind() -> VersionKind {
    VersionKind::Release
}

#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct VersionManifest {
    #[serde(default)]
    pub latest: LatestVersions,
    #[serde(default)]
    pub versions: Vec<VersionEntry>,
}

/// What the version screen asks for. Empty `kinds` means every kind.
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
pub struct VersionFilter {
    #[serde(default)]
    pub kinds: Vec<VersionKind>,
    #[serde(default)]
    pub query: String,
    #[serde(default)]
    pub limit: Option<usize>,
}

impl VersionFilter {
    pub fn all() -> Self {
        Self::default()
    }

    pub fn releases() -> Self {
        Self {
            kinds: vec![VersionKind::Release],
            ..Self::default()
        }
    }

    pub fn matches(&self, entry: &VersionEntry) -> bool {
        if !self.kinds.is_empty() && !self.kinds.iter().any(|kind| kind == &entry.kind) {
            return false;
        }
        let query = self.query.trim().to_lowercase();
        if query.is_empty() {
            return true;
        }
        entry.id.to_lowercase().contains(&query)
    }
}

impl VersionManifest {
    pub fn parse(json: &str) -> Result<Self> {
        let manifest: VersionManifest = serde_json::from_str(json)?;
        if manifest.versions.is_empty() {
            return Err(ManifestError::Missing("versions"));
        }
        Ok(manifest)
    }

    pub fn get(&self, id: &str) -> Option<&VersionEntry> {
        self.versions.iter().find(|entry| entry.id == id)
    }

    /// Newest first. Mojang writes `releaseTime` as an ISO-8601 UTC stamp, so a
    /// plain string comparison orders them correctly; equal stamps fall back to
    /// the id so the order is stable between calls.
    pub fn select(&self, filter: &VersionFilter) -> Vec<VersionEntry> {
        let mut selected: Vec<VersionEntry> = self
            .versions
            .iter()
            .filter(|entry| filter.matches(entry))
            .cloned()
            .collect();
        selected.sort_by(|a, b| match b.release_time.cmp(&a.release_time) {
            Ordering::Equal => b.id.cmp(&a.id),
            other => other,
        });
        if let Some(limit) = filter.limit {
            selected.truncate(limit);
        }
        selected
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const MANIFEST: &str = r#"{
      "latest": {"release": "26.4.1", "snapshot": "26.5-snapshot-1"},
      "versions": [
        {"id": "1.20.1", "type": "release", "url": "https://example.invalid/1.20.1.json",
         "time": "2023-06-12T12:00:00+00:00", "releaseTime": "2023-06-12T12:00:00+00:00"},
        {"id": "26.4.1", "type": "release", "url": "https://example.invalid/26.4.1.json",
         "time": "2026-12-20T10:00:00+00:00", "releaseTime": "2026-12-20T10:00:00+00:00"},
        {"id": "26.5-snapshot-1", "type": "snapshot", "url": "https://example.invalid/snap.json",
         "time": "2026-12-28T10:00:00+00:00", "releaseTime": "2026-12-28T10:00:00+00:00"},
        {"id": "b1.7.3", "type": "old_beta", "url": "https://example.invalid/beta.json",
         "time": "2011-07-08T10:00:00+00:00", "releaseTime": "2011-07-08T10:00:00+00:00"}
      ]
    }"#;

    #[test]
    fn the_manifest_parses_with_its_kinds() {
        let manifest = VersionManifest::parse(MANIFEST).unwrap();
        assert_eq!(manifest.latest.release, "26.4.1");
        assert_eq!(manifest.versions.len(), 4);
        assert!(manifest.get("26.4.1").unwrap().kind.is_release());
        assert_eq!(
            manifest.get("26.5-snapshot-1").unwrap().kind,
            VersionKind::Snapshot
        );
        assert_eq!(
            manifest.get("b1.7.3").unwrap().kind,
            VersionKind::OldBeta
        );
    }

    #[test]
    fn selection_is_newest_first() {
        let manifest = VersionManifest::parse(MANIFEST).unwrap();
        let ids: Vec<String> = manifest
            .select(&VersionFilter::all())
            .into_iter()
            .map(|entry| entry.id)
            .collect();
        assert_eq!(ids, ["26.5-snapshot-1", "26.4.1", "1.20.1", "b1.7.3"]);
    }

    #[test]
    fn the_release_filter_drops_snapshots_and_old_betas() {
        let manifest = VersionManifest::parse(MANIFEST).unwrap();
        let ids: Vec<String> = manifest
            .select(&VersionFilter::releases())
            .into_iter()
            .map(|entry| entry.id)
            .collect();
        assert_eq!(ids, ["26.4.1", "1.20.1"]);
    }

    #[test]
    fn the_query_matches_part_of_the_id_and_ignores_case() {
        let manifest = VersionManifest::parse(MANIFEST).unwrap();
        let filter = VersionFilter {
            query: "26.4".to_string(),
            ..VersionFilter::all()
        };
        let ids: Vec<String> = manifest
            .select(&filter)
            .into_iter()
            .map(|entry| entry.id)
            .collect();
        assert_eq!(ids, ["26.4.1"]);
    }

    #[test]
    fn the_limit_applies_after_sorting() {
        let manifest = VersionManifest::parse(MANIFEST).unwrap();
        let filter = VersionFilter {
            limit: Some(2),
            ..VersionFilter::all()
        };
        let ids: Vec<String> = manifest
            .select(&filter)
            .into_iter()
            .map(|entry| entry.id)
            .collect();
        assert_eq!(ids, ["26.5-snapshot-1", "26.4.1"]);
    }

    #[test]
    fn an_empty_version_list_is_an_error_not_an_empty_screen() {
        let error = VersionManifest::parse(r#"{"latest":{},"versions":[]}"#).unwrap_err();
        assert_eq!(error, ManifestError::Missing("versions"));
    }

    #[test]
    fn a_filter_survives_a_json_round_trip() {
        let filter: VersionFilter =
            serde_json::from_str(r#"{"kinds":["release","snapshot"],"query":"26","limit":40}"#)
                .unwrap();
        assert_eq!(filter.kinds, vec![VersionKind::Release, VersionKind::Snapshot]);
        assert_eq!(filter.limit, Some(40));
        let back = serde_json::to_string(&filter).unwrap();
        assert!(back.contains("\"release\""));
    }
}
