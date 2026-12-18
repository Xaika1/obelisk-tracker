#include "webprofiles.h"

#include <QQuickWebEngineProfile>

#include "profiles.h"
#include "schemehandler.h"

WebProfiles::WebProfiles(Profiles *profiles, const QString &webRoot, const QString &storage, QObject *parent)
    : QObject(parent), m_profiles(profiles), m_handler(new SchemeHandler(webRoot, this)), m_storage(storage) {
    m_shown = m_profiles->current();
    connect(m_profiles, &Profiles::changed, this, [this] {
        if (m_profiles->current() != m_shown) {
            m_shown = m_profiles->current();
            emit currentChanged();
        }
    });
}

QObject *WebProfiles::current() {
    return make(m_profiles->current());
}

QQuickWebEngineProfile *WebProfiles::make(const QString &id) {
    if (auto *p = m_made.value(id))
        return p;
    auto *p = new QQuickWebEngineProfile(this);
    p->setStorageName("p-" + id);
    p->setOffTheRecord(false);
    p->setPersistentStoragePath(m_storage + "/" + id);
    p->setCachePath(m_storage + "/" + id + "/cache");
    p->setHttpCacheType(QQuickWebEngineProfile::NoCache);
    p->installUrlSchemeHandler(SchemeHandler::scheme, m_handler);
    m_made.insert(id, p);
    return p;
}
