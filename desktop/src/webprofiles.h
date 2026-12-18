#pragma once

#include <QHash>
#include <QObject>

class Profiles;
class QQuickWebEngineProfile;
class SchemeHandler;

class WebProfiles : public QObject {
    Q_OBJECT
    Q_PROPERTY(QObject *current READ current NOTIFY currentChanged)

public:
    WebProfiles(Profiles *profiles, const QString &webRoot, const QString &storage, QObject *parent = nullptr);

    QObject *current();
    QQuickWebEngineProfile *profile(const QString &id) { return make(id); }

signals:
    void currentChanged();

private:
    QQuickWebEngineProfile *make(const QString &id);

    Profiles *m_profiles;
    SchemeHandler *m_handler;
    QString m_storage;
    QString m_shown;
    QHash<QString, QQuickWebEngineProfile *> m_made;
};
