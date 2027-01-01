//! Maven coordinates as they appear in a library `name`, and the repository path
//! they map to.

use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct MavenName {
    pub group: String,
    pub artifact: String,
    pub version: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub classifier: Option<String>,
    pub extension: String,
}

impl MavenName {
    /// `org.lwjgl:lwjgl:3.3.3` or `org.lwjgl:lwjgl:3.3.3:natives-linux` or
    /// `net.java:jinput:2.0.9@jar`.
    pub fn parse(name: &str) -> Option<Self> {
        let (coords, extension) = match name.split_once('@') {
            Some((coords, ext)) if !ext.is_empty() => (coords, ext.to_string()),
            _ => (name, "jar".to_string()),
        };
        let mut parts = coords.split(':');
        let group = parts.next()?.trim();
        let artifact = parts.next()?.trim();
        let version = parts.next()?.trim();
        if group.is_empty() || artifact.is_empty() || version.is_empty() {
            return None;
        }
        let classifier = parts.next().map(|value| value.trim().to_string());
        if parts.next().is_some() {
            return None;
        }
        Some(Self {
            group: group.to_string(),
            artifact: artifact.to_string(),
            version: version.to_string(),
            classifier: classifier.filter(|value| !value.is_empty()),
            extension,
        })
    }

    /// Path below a Maven repository root.
    pub fn path(&self) -> String {
        let file = match &self.classifier {
            Some(classifier) => format!(
                "{}-{}-{}.{}",
                self.artifact, self.version, classifier, self.extension
            ),
            None => format!("{}-{}.{}", self.artifact, self.version, self.extension),
        };
        format!(
            "{}/{}/{}/{}",
            self.group.replace('.', "/"),
            self.artifact,
            self.version,
            file
        )
    }

    pub fn with_classifier(&self, classifier: &str) -> Self {
        let mut next = self.clone();
        next.classifier = Some(classifier.to_string());
        next
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn plain_coordinates_map_to_the_repository_path() {
        let name = MavenName::parse("org.lwjgl:lwjgl:3.3.3").unwrap();
        assert_eq!(name.path(), "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3.jar");
    }

    #[test]
    fn a_classifier_becomes_part_of_the_file_name() {
        let name = MavenName::parse("org.lwjgl:lwjgl:3.3.3:natives-linux").unwrap();
        assert_eq!(
            name.path(),
            "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar"
        );
    }

    #[test]
    fn a_group_with_dots_becomes_directories() {
        let name = MavenName::parse("net.minecraftforge:forge:1.20.1-47.2.0").unwrap();
        assert_eq!(
            name.path(),
            "net/minecraftforge/forge/1.20.1-47.2.0/forge-1.20.1-47.2.0.jar"
        );
    }

    #[test]
    fn an_explicit_extension_is_honoured() {
        let name = MavenName::parse("com.example:thing:1.0@zip").unwrap();
        assert_eq!(name.path(), "com/example/thing/1.0/thing-1.0.zip");
    }

    #[test]
    fn malformed_coordinates_are_rejected() {
        assert!(MavenName::parse("org.lwjgl:lwjgl").is_none());
        assert!(MavenName::parse("").is_none());
        assert!(MavenName::parse("a:b:c:d:e").is_none());
    }

    #[test]
    fn adding_a_classifier_keeps_the_rest() {
        let name = MavenName::parse("org.lwjgl:lwjgl:3.3.3").unwrap();
        let native = name.with_classifier("natives-linux");
        assert_eq!(native.path(), "org/lwjgl/lwjgl/3.3.3/lwjgl-3.3.3-natives-linux.jar");
        assert_eq!(name.classifier, None);
    }
}
