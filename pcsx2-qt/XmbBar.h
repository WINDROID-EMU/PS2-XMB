// SPDX-FileCopyrightText: 2002-2026 PCSX2 Dev Team
// SPDX-License-Identifier: GPL-3.0+

#pragma once

#include <QtCore/QElapsedTimer>
#include <QtCore/QList>
#include <QtCore/QPoint>
#include <QtGui/QIcon>
#include <QtWidgets/QWidget>

#include <functional>

class QHBoxLayout;
class QLabel;
class QTimer;
class QToolButton;

/// The horizontal category bar of the XMB interface. Categories are added by
/// MainWindow after construction; each one fires a callback with the global
/// position where a popup menu should open (the bottom-left of the button).
class XmbBar final : public QWidget
{
	Q_OBJECT

public:
	using ActivateCallback = std::function<void(const QPoint& global_bottom_left)>;

	explicit XmbBar(QWidget* parent = nullptr);
	~XmbBar() override;

	void addCategory(const QString& label, const QIcon& icon, ActivateCallback callback);

protected:
	void paintEvent(QPaintEvent* event) override;
	void showEvent(QShowEvent* event) override;
	bool eventFilter(QObject* watched, QEvent* event) override;

private:
	void updateClock();

	QHBoxLayout* m_layout;
	QLabel* m_clock;
	QTimer* m_clock_timer;
	QElapsedTimer m_hover_sound_timer;
	QElapsedTimer m_warmup_timer;
	QList<QToolButton*> m_buttons;
};
