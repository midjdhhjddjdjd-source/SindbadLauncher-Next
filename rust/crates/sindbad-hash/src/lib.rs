//! Hashing helpers. Every file the launcher downloads is verified with one of
//! these before it is used, so the functions here are deliberately boring and
//! allocation-light.

use sha1::{Digest, Sha1};
use sha2::Sha256;
use std::fs::File;
use std::io::{self, Read};
use std::path::Path;

/// Size of the buffer used when hashing a file. 64 KiB keeps the syscall count
/// low on phones without holding a large allocation.
const CHUNK: usize = 64 * 1024;

pub fn sha1_hex(bytes: &[u8]) -> String {
    let mut hasher = Sha1::new();
    hasher.update(bytes);
    to_hex(&hasher.finalize())
}

pub fn sha256_hex(bytes: &[u8]) -> String {
    let mut hasher = Sha256::new();
    hasher.update(bytes);
    to_hex(&hasher.finalize())
}

pub fn sha1_file(path: &Path) -> io::Result<String> {
    let mut file = File::open(path)?;
    let mut hasher = Sha1::new();
    let mut buf = vec![0u8; CHUNK];
    loop {
        let read = file.read(&mut buf)?;
        if read == 0 {
            break;
        }
        hasher.update(&buf[..read]);
    }
    Ok(to_hex(&hasher.finalize()))
}

pub fn sha256_file(path: &Path) -> io::Result<String> {
    let mut file = File::open(path)?;
    let mut hasher = Sha256::new();
    let mut buf = vec![0u8; CHUNK];
    loop {
        let read = file.read(&mut buf)?;
        if read == 0 {
            break;
        }
        hasher.update(&buf[..read]);
    }
    Ok(to_hex(&hasher.finalize()))
}

/// Verify a file against an expected SHA-1 hex digest. A missing file is not an
/// error, it is simply not verified: `Ok(false)`.
pub fn verify_file(path: &Path, expected_sha1: &str) -> io::Result<bool> {
    if !path.is_file() {
        return Ok(false);
    }
    let actual = sha1_file(path)?;
    Ok(actual.eq_ignore_ascii_case(expected_sha1.trim()))
}

fn to_hex(bytes: &[u8]) -> String {
    let mut out = String::with_capacity(bytes.len() * 2);
    for byte in bytes {
        out.push(char::from_digit((byte >> 4) as u32, 16).unwrap());
        out.push(char::from_digit((byte & 0x0f) as u32, 16).unwrap());
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::Write;

    fn temp_file(name: &str, contents: &[u8]) -> std::path::PathBuf {
        let mut path = std::env::temp_dir();
        path.push(format!("sindbad-hash-test-{}-{}", std::process::id(), name));
        let mut file = File::create(&path).unwrap();
        file.write_all(contents).unwrap();
        path
    }

    #[test]
    fn sha1_matches_the_reference_vectors() {
        assert_eq!(sha1_hex(b"abc"), "a9993e364706816aba3e25717850c26c9cd0d89d");
        assert_eq!(sha1_hex(b""), "da39a3ee5e6b4b0d3255bfef95601890afd80709");
    }

    #[test]
    fn sha256_matches_the_reference_vectors() {
        assert_eq!(
            sha256_hex(b"abc"),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"
        );
    }

    #[test]
    fn file_hashing_matches_in_memory_hashing() {
        let payload: Vec<u8> = (0..200_000u32).map(|i| (i % 251) as u8).collect();
        let path = temp_file("big", &payload);
        assert_eq!(sha1_file(&path).unwrap(), sha1_hex(&payload));
        assert_eq!(sha256_file(&path).unwrap(), sha256_hex(&payload));
        std::fs::remove_file(path).unwrap();
    }

    #[test]
    fn verify_accepts_upper_case_and_rejects_wrong_digests() {
        let path = temp_file("verify", b"sindbad");
        let good = sha1_hex(b"sindbad");
        assert!(verify_file(&path, &good).unwrap());
        assert!(verify_file(&path, &good.to_uppercase()).unwrap());
        assert!(!verify_file(&path, "0000000000000000000000000000000000000000").unwrap());
        std::fs::remove_file(&path).unwrap();
    }

    #[test]
    fn a_missing_file_is_not_verified_and_not_an_error() {
        let mut path = std::env::temp_dir();
        path.push("sindbad-hash-test-does-not-exist");
        assert!(!verify_file(&path, "whatever").unwrap());
    }
}
