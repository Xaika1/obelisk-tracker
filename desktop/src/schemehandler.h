#pragma once

#include <QWebEngineUrlSchemeHandler>

class SchemeHandler : public QWebEngineUrlSchemeHandler {
    Q_OBJECT

public:
    explicit SchemeHandler(const QString &root, QObject *parent = nullptr) : QWebEngineUrlSchemeHandler(parent), m_root(root) {}

    static constexpr const char *scheme = "ot";
    static void registerScheme();
    void requestStarted(QWebEngineUrlRequestJob *job) override;

private:
    QString m_root;
};
