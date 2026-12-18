#include "profiles.h"

#include <QDir>
#include <QFile>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QSaveFile>
#include <QUuid>

Profiles::Profiles(const QString &dir, QObject *parent) : QObject(parent), m_file(dir + "/profiles.json") {
    QDir().mkpath(dir);
    load();
    if (m_entries.isEmpty()) {
        m_entries << Entry{"main", QString(), QString(), QString()};
        m_current = "main";
        save();
    }
    if (indexOf(m_current) < 0)
        m_current = m_entries.first().id;
}

void Profiles::load() {
    QFile file(m_file);
    if (!file.open(QIODevice::ReadOnly))
        return;
    const QJsonObject root = QJsonDocument::fromJson(file.readAll()).object();
    for (const QJsonValue &v : root.value("profiles").toArray()) {
        const QJsonObject o = v.toObject();
        const QString id = o.value("id").toString();
        if (id.isEmpty() || indexOf(id) >= 0)
            continue;
        m_entries << Entry{id, o.value("name").toString(id), o.value("device").toString(), o.value("address").toString()};
    }
    m_current = root.value("current").toString();
}

bool Profiles::save() {
    QJsonArray arr;
    for (const Entry &e : m_entries)
        arr.append(QJsonObject{{"id", e.id}, {"name", e.name}, {"device", e.device}, {"address", e.address}});
    QSaveFile file(m_file);
    file.setDirectWriteFallback(false);
    if (!file.open(QIODevice::WriteOnly)
        || file.write(QJsonDocument(QJsonObject{{"current", m_current}, {"profiles", arr}}).toJson()) < 0
        || !file.commit()) {
        m_error = tr("Can't save profiles to %1").arg(m_file);
        emit changed();
        return false;
    }
    m_error.clear();
    return true;
}

int Profiles::indexOf(const QString &id) const {
    for (int i = 0; i < m_entries.size(); ++i) {
        if (m_entries[i].id == id)
            return i;
    }
    return -1;
}

QVariantList Profiles::list() const {
    QVariantList out;
    for (const Entry &e : m_entries)
        out << QVariantMap{{"id", e.id}, {"name", e.name.isEmpty() ? tr("My phone") : e.name}, {"device", e.device}};
    return out;
}

int Profiles::currentIndex() const {
    return indexOf(m_current);
}

QString Profiles::add(const QString &name) {
    const QString clean = name.trimmed();
    if (clean.isEmpty())
        return {};
    const QString id = QUuid::createUuid().toString(QUuid::Id128).left(10);
    m_entries << Entry{id, clean, QString(), QString()};
    m_current = id;
    save();
    emit changed();
    return id;
}

bool Profiles::select(const QString &id) {
    if (indexOf(id) < 0)
        return false;
    if (id != m_current) {
        m_current = id;
        save();
        emit changed();
    }
    return true;
}

bool Profiles::rename(const QString &id, const QString &name) {
    const int i = indexOf(id);
    if (i < 0 || name.trimmed().isEmpty())
        return false;
    m_entries[i].name = name.trimmed();
    save();
    emit changed();
    return true;
}

bool Profiles::remove(const QString &id) {
    const int i = indexOf(id);
    if (i < 0 || m_entries.size() < 2)
        return false;
    m_entries.removeAt(i);
    if (m_current == id)
        m_current = m_entries.first().id;
    save();
    emit changed();
    return true;
}

bool Profiles::setDevice(const QString &id, const QString &device) {
    const int i = indexOf(id);
    if (i < 0)
        return false;
    if (m_entries[i].device != device) {
        m_entries[i].device = device;
        m_entries[i].address.clear();
        save();
        emit changed();
    }
    return true;
}

bool Profiles::setAddress(const QString &id, const QString &address) {
    const int i = indexOf(id);
    if (i < 0)
        return false;
    if (m_entries[i].address != address) {
        m_entries[i].address = address;
        save();
    }
    return true;
}
