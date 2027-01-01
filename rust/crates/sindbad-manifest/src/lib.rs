//! Mojang metadata: the version manifest, a single version's JSON (including
//! `inheritsFrom`), rule evaluation, Maven coordinates, and the asset index.
//!
//! Nothing here touches the network or the file system. The launcher fetches the
//! bytes and this crate turns them into the lists the rest of the app works with.

pub mod assets;
pub mod error;
pub mod manifest;
pub mod maven;
pub mod rules;
pub mod version;

pub use assets::{AssetIndexFile, AssetObject, object_path};
pub use error::{ManifestError, Result};
pub use manifest::{LatestVersions, VersionEntry, VersionFilter, VersionKind, VersionManifest};
pub use maven::MavenName;
pub use rules::{Rule, RuleAction, RuleContext, OsRule, allowed};
pub use version::{
    Argument, Arguments, Artifact, AssetIndexRef, JavaVersion, Library, LibraryDownloads,
    LibraryKind, ResolvedLibrary, VersionJson, merge, resolve_libraries,
};
