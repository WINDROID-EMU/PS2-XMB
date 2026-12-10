// SPDX-FileCopyrightText: 2002-2026 PCSX2 Dev Team
// SPDX-License-Identifier: GPL-3.0+

#include "XmbBar.h"

#include "XmbTheme.h"

#include <QtCore/QDateTime>
#include <QtCore/QElapsedTimer>
#include <QtCore/QTimer>
#include <QtGui/QFocusEvent>
#include <QtGui/QKeyEvent>
#include <QtGui/QLinearGradient>
#include <QtGui/QPainter>
#include <QtGui/QPaintEvent>
#include <QtWidgets/QHBoxLayout>
#include <QtWidgets/QLabel>
#include <QtWidgets/QToolButton>

XmbBar::XmbBar(QWidget* parent)
	: QWidget(parent)
{
	setObjectName(QStringLiteral("xmbBar"));
	setAutoFillBackground(false);

	m_layout = new QHBoxLayout(this);
	m_layout->setContentsMargins(48, 4, 24, 6);
	m_layout->setSpacing(4);

	m_layout->addStretch(1);

	m_clock = new QLabel(this);
	m_clock->setObjectName(QStringLiteral("xmbClock"));
	m_clock->setAlignment(Qt::AlignRight | Qt::AlignVCenter);
	m_layout->addWidget(m_clock);

	m_hover_sound_timer.start();
	m_warmup_timer.start();

	m_clock_timer = new QTimer(this);
	m_clock_timer->setInterval(1000);
	connect(m_clock_timer, &QTimer::timeout, this, &XmbBar::updateClock);
	m_clock_timer->start();
	updateClock();
}

XmbBar::~XmbBar() = default;

void XmbBar::addCategory(const QString& label, const QIcon& icon, ActivateCallback callback)
{
	QToolButton* button = new QToolButton(this);
	button->setObjectName(QStringLiteral("xmbCategory"));
	button->setToolButtonStyle(Qt::ToolButtonTextUnderIcon);
	button->setIcon(icon);
	button->setIconSize(QSize(56, 56));
	button->setText(label);
	button->setCursor(Qt::PointingHandCursor);
	button->setAutoRaise(true);
	button->setFocusPolicy(Qt::StrongFocus);
	button->installEventFilter(this);

	connect(button, &QToolButton::clicked, this, [this, button, callback = std::move(callback)]() {
		XmbTheme::PlaySelectSound();
		if (callback)
			callback(button->mapToGlobal(QPoint(0, button->height())));
	});

	// Insert before the stretch and the clock, which stay at the end.
	m_layout->insertWidget(m_buttons.size(), button);
	m_buttons.push_back(button);
}

void XmbBar::updateClock()
{
	m_clock->setText(QDateTime::currentDateTime().toString(QStringLiteral("HH:mm")));
	m_clock->setToolTip(QDateTime::currentDateTime().toString(QStringLiteral("dddd, dd MMMM yyyy")));
}

bool XmbBar::eventFilter(QObject* watched, QEvent* event)
{
	bool play = false;

	if (event->type() == QEvent::KeyPress)
	{
		QToolButton* button = qobject_cast<QToolButton*>(watched);
		if (button)
		{
			const int index = m_buttons.indexOf(button);
			const int key = static_cast<QKeyEvent*>(event)->key();
			if (key == Qt::Key_Left || key == Qt::Key_Right)
			{
				const int direction = (key == Qt::Key_Right) ? 1 : -1;
				const int count = m_buttons.size();
				for (int step = 1; step <= count; step++)
				{
					QToolButton* candidate = m_buttons[((index + direction * step) % count + count) % count];
					if (candidate->isVisible())
					{
						candidate->setFocus(Qt::ShortcutFocusReason);
						break;
					}
				}

				return true;
			}
			else if (key == Qt::Key_Return || key == Qt::Key_Enter)
			{
				button->click();
				return true;
			}
		}
	}
	else if (event->type() == QEvent::FocusIn)
	{
		// Keyboard traversal is what the scroll tick is for; focus arriving
		// from a mouse click or from the window being activated would double
		// up with the Enter handler below.
		const Qt::FocusReason reason = static_cast<QFocusEvent*>(event)->reason();
		play = (reason == Qt::TabFocusReason || reason == Qt::BacktabFocusReason || reason == Qt::ShortcutFocusReason);
	}
	else if (event->type() == QEvent::Enter)
	{
		play = true;
	}

	// Whenever the bar is mapped, the cursor may already be resting on a
	// category; that is not the user browsing the interface, so stay quiet
	// for a moment after every show.
	if (play && m_warmup_timer.elapsed() >= 500 && m_hover_sound_timer.elapsed() >= 75)
	{
		// XMB repeats the scroll tick quickly while the selection moves; at
		// least don't spawn one process per pixel of mouse movement over a
		// button.
		m_hover_sound_timer.restart();
		XmbTheme::PlayScrollSound();
	}

	return QWidget::eventFilter(watched, event);
}

void XmbBar::showEvent(QShowEvent* event)
{
	m_warmup_timer.restart();
	QWidget::showEvent(event);
}

void XmbBar::paintEvent(QPaintEvent* event)
{
	QWidget::paintEvent(event);

	// The XMB line that runs along the bottom of the category bar, fading out
	// at both edges.
	QPainter painter(this);
	const int y = height() - 4;

	const QPixmap line = XmbTheme::GetLinePixmap();
	if (!line.isNull())
	{
		painter.setRenderHint(QPainter::SmoothPixmapTransform);
		painter.drawPixmap(QRect(0, y, width(), 3), line);
		return;
	}

	QLinearGradient gradient(0, y, width(), y);
	gradient.setColorAt(0.0, QColor(255, 255, 255, 0));
	gradient.setColorAt(0.12, QColor(255, 255, 255, 110));
	gradient.setColorAt(0.88, QColor(255, 255, 255, 110));
	gradient.setColorAt(1.0, QColor(255, 255, 255, 0));
	painter.fillRect(QRect(0, y, width(), 3), gradient);
}
