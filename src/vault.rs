//! Local authenticated file format, independent of the WebView profile.
use aes_gcm::{Aes256Gcm, KeyInit, Nonce, aead::{Aead, Payload}};
use pbkdf2::pbkdf2_hmac;
use rand::{RngCore, rngs::OsRng};
use serde::{Deserialize, Serialize};
use sha2::Sha256;
use std::{fs, io::Write, path::{Path, PathBuf}};
use zeroize::{Zeroize, Zeroizing};
use crate::navigation::origin;

const MAGIC: &[u8; 8] = b"RLMVLT01";
const ITERATIONS: u32 = 600_000;
const HEADER: usize = 36;
const MAX_FILE: u64 = 8 * 1024 * 1024;
type Result<T> = std::result::Result<T, String>;

#[derive(Clone, Deserialize, Serialize, Zeroize)]
#[zeroize(drop)]
pub struct Entry {
    pub origin: String,
    pub username: String,
    pub password: String,
}
impl Entry {
    pub fn new(site: &str, user: String, password: String) -> Result<Self> {
        let origin = origin(site).ok_or("Укажите полный HTTPS-адрес сайта")?;
        if user.len() > 4096 || password.is_empty() || password.len() > 16384 {
            return Err("Некорректная длина логина или пароля".into());
        }
        Ok(Self { origin, username: user, password })
    }
}
pub struct Vault {
    path: PathBuf,
    salt: [u8; 16],
    key: Zeroizing<[u8;32]>,
    pub entries: Vec<Entry>,
}
fn derive(master: &str, salt: &[u8;16]) -> Zeroizing<[u8;32]> {
    let mut key = Zeroizing::new([0u8;32]);
    pbkdf2_hmac::<Sha256>(master.as_bytes(), salt, ITERATIONS, &mut key[..]);
    key
}
fn cipher(key: &[u8;32]) -> Result<Aes256Gcm> {
    Aes256Gcm::new_from_slice(key).map_err(|_| "Ошибка ключа".into())
}
impl Vault {
    pub fn create(path: &Path, master: &str) -> Result<Self> {
        if master.chars().count() < 12 { return Err("Мастер-пароль: минимум 12 символов".into()); }
        if path.exists() { return Err("Хранилище уже существует".into()); }
        let mut salt = [0;16];
        OsRng.fill_bytes(&mut salt);
        let vault = Self { path: path.into(), salt, key: derive(master, &salt), entries: vec![] };
        vault.write(&vault.entries, true)?;
        Ok(vault)
    }
    pub fn open(path: &Path, master: &str) -> Result<Self> {
        if fs::metadata(path).map_err(|_| "Нет хранилища")?.len() > MAX_FILE {
            return Err("Файл слишком большой".into());
        }
        let data = fs::read(path).map_err(|_| "Не удалось прочитать хранилище")?;
        if data.len() < HEADER + 16 || &data[..8] != MAGIC { return Err("Неизвестный формат хранилища".into()); }
        let salt: [u8;16] = data[8..24].try_into().unwrap();
        let key = derive(master, &salt);
        let plain = Zeroizing::new(cipher(&key)?.decrypt(Nonce::from_slice(&data[24..36]),
            Payload { msg: &data[HEADER..], aad: &data[..HEADER] })
            .map_err(|_| "Неверный мастер-пароль или повреждённый файл")?);
        let entries: Vec<Entry> = serde_json::from_slice(&plain).map_err(|_| "Повреждённые записи")?;
        if entries.len() > 10000 || entries.iter().any(|e| origin(&e.origin).as_deref() != Some(e.origin.as_str()) || e.password.is_empty()) {
            return Err("Некорректные записи".into());
        }
        Ok(Self { path: path.into(), salt, key, entries })
    }
    fn write(&self, entries: &[Entry], new: bool) -> Result<()> {
        let plain = Zeroizing::new(serde_json::to_vec(entries).map_err(|_| "Ошибка формата")?);
        let mut nonce = [0;12];
        OsRng.fill_bytes(&mut nonce);
        let mut header = Vec::with_capacity(HEADER);
        header.extend_from_slice(MAGIC);
        header.extend_from_slice(&self.salt);
        header.extend_from_slice(&nonce);
        let encrypted = cipher(&self.key)?.encrypt(Nonce::from_slice(&nonce),
            Payload { msg: &plain, aad: &header }).map_err(|_| "Ошибка шифрования")?;
        if (header.len()+encrypted.len()) as u64 > MAX_FILE { return Err("Хранилище заполнено".into()); }
        let parent = self.path.parent().ok_or("Нет папки хранилища")?;
        let mut temp = tempfile::NamedTempFile::new_in(parent).map_err(|_| "Не удалось создать файл")?;
        temp.write_all(&header).and_then(|_| temp.write_all(&encrypted)).and_then(|_| temp.as_file().sync_all())
            .map_err(|_| "Не удалось записать хранилище")?;
        if new { temp.persist_noclobber(&self.path).map_err(|_| "Хранилище уже существует или недоступно")?; }
        else { temp.persist(&self.path).map_err(|_| "Не удалось обновить хранилище")?; }
        #[cfg(unix)] { let _ = fs::File::open(parent).and_then(|f| f.sync_all()); }
        Ok(())
    }
    pub fn upsert(&mut self, entry: Entry) -> Result<()> {
        let mut next = self.entries.clone();
        if let Some(old) = next.iter_mut().find(|e| e.origin == entry.origin && e.username == entry.username) {
            *old = entry;
        } else { next.push(entry); }
        if next.len()>10000 { return Err("Слишком много записей".into()); }
        self.write(&next, false)?;
        self.entries = next;
        Ok(())
    }
    pub fn remove(&mut self, index: usize) -> Result<()> {
        if index >= self.entries.len() { return Err("Запись не найдена".into()); }
        let mut next = self.entries.clone(); next.remove(index);
        self.write(&next, false)?;
        self.entries = next;
        Ok(())
    }
}
pub fn generate() -> String {
    use rand::Rng;
    // Unbiased selection (rejection sampling in rand), 24 symbols.
    const ALPHABET: &[u8] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789!@#$%_-+=";
    let mut rng = OsRng;
    (0..24).map(|_| ALPHABET[rng.gen_range(0..ALPHABET.len())] as char).collect()
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn vault_roundtrip_and_authentication() {
        let dir = tempfile::tempdir().unwrap();
        let p = dir.path().join("vault");
        let m = "correct horse moon bridge";
        let mut v = Vault::create(&p, m).unwrap();
        v.upsert(Entry::new("https://example.com/account", "test".into(), "secret-123".into()).unwrap()).unwrap();
        let raw = fs::read(&p).unwrap();
        assert!(!raw.windows(10).any(|s| s == b"secret-123"));
        drop(v);
        assert!(Vault::open(&p, "incorrect password").is_err());
        let mut v = Vault::open(&p, m).unwrap();
        assert_eq!(v.entries[0].password, "secret-123");
        v.upsert(Entry::new("https://example.com", "test".into(), "changed".into()).unwrap()).unwrap();
        assert_eq!(v.entries.len(), 1);
        v.remove(0).unwrap();
        assert!(Vault::open(&p, m).unwrap().entries.is_empty());
        let mut bytes=fs::read(&p).unwrap(); let last=bytes.len()-1; bytes[last]^=1; fs::write(&p, bytes).unwrap();
        assert!(Vault::open(&p,m).is_err());
    }
    #[test] fn invalid_sites() {
        assert!(Entry::new("http://example.com", "x".into(), "p".into()).is_err());
        assert!(Entry::new("https://example.com@evil.com", "x".into(), "p".into()).is_err());
    }
}
