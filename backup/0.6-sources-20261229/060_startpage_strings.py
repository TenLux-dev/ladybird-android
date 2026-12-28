#!/usr/bin/env python3
"""Add 0.6 startpage strings to values/strings.xml (EN) and values-ru/strings.xml (RU)."""
from pathlib import Path

R = Path("/root/lb-sb/UI/Android/src/main/res")
EN = [
    ("start_edit", "Edit"),
    ("start_done", "Done"),
    ("start_reset", "Reset"),
    ("start_reset_title", "Reset start page?"),
    ("start_reset_message", "Widgets will return to the default layout. Notes will be removed."),
    ("start_reset_done", "Start page reset"),
    ("start_add_widget", "Add widget"),
    ("start_page_empty", "Nothing here yet · + Add widget"),
    ("start_private_empty", "Personal widgets are hidden in private mode"),
    ("start_widget_search", "Search"),
    ("start_widget_top_sites", "Top sites"),
    ("start_widget_clock", "Clock"),
    ("start_widget_note", "Note"),
    ("start_widget_unknown", "Widget"),
    ("start_widget_label", "Widget “%1$s”, edit"),
    ("start_catalog_item", "%1$s · %2$s"),
    ("start_move_up", "Move up"),
    ("start_move_down", "Move down"),
    ("start_move_to_page", "Move to screen…"),
    ("start_move_to_page_title", "Move to screen"),
    ("start_page_name", "Screen %1$d"),
    ("start_delete", "Delete"),
    ("start_undo_removed", "Widget removed"),
    ("start_undo", "Undo"),
    ("start_search_locked", "Search stays on the start page"),
    ("start_limit_total", "Remove something first"),
    ("start_limit_page", "This screen already has 8 widgets — remove something first"),
    ("start_move_handle", "Drag"),
    ("start_item_menu", "Widget menu"),
    ("start_remove_item", "Remove widget"),
    ("start_page_dot_desc", "Page %1$d of %2$d"),
    ("start_page_announce", "Page %1$d of %2$d"),
    ("start_note_hint", "Note…"),
    ("start_top_sites_empty", "Frequent sites will appear here"),
    ("start_move_page_item", "%1$s · screen %2$d"),
]
RU = {
    "start_edit": "Изменить",
    "start_done": "Готово",
    "start_reset": "Сбросить",
    "start_reset_title": "Сбросить стартовую?",
    "start_reset_message": "Виджеты вернутся к стандартному набору. Заметки будут удалены.",
    "start_reset_done": "Стартовая сброшена",
    "start_add_widget": "Добавить виджет",
    "start_page_empty": "Здесь пока пусто · + Добавить виджет",
    "start_private_empty": "В приватном режиме личные виджеты скрыты",
    "start_widget_search": "Поиск",
    "start_widget_top_sites": "Топ-сайты",
    "start_widget_clock": "Часы",
    "start_widget_note": "Заметка",
    "start_widget_unknown": "Виджет",
    "start_widget_label": "Виджет «%1$s», изменить",
    "start_catalog_item": "%1$s · %2$s",
    "start_move_up": "Переместить выше",
    "start_move_down": "Переместить ниже",
    "start_move_to_page": "Переместить на экран…",
    "start_move_to_page_title": "На какой экран?",
    "start_page_name": "Экран %1$d",
    "start_delete": "Удалить",
    "start_undo_removed": "Виджет убран",
    "start_undo": "Вернуть",
    "start_search_locked": "Поиск остаётся на стартовой",
    "start_limit_total": "Сначала уберите что-нибудь",
    "start_limit_page": "На экране уже 8 виджетов — сначала уберите что-нибудь",
    "start_move_handle": "Перетащить",
    "start_item_menu": "Меню виджета",
    "start_remove_item": "Удалить виджет",
    "start_page_dot_desc": "Страница %1$d из %2$d",
    "start_page_announce": "Страница %1$d из %2$d",
    "start_note_hint": "Заметка…",
    "start_top_sites_empty": "Здесь появятся частые сайты",
    "start_move_page_item": "%1$s · экран %2$d",
}


def esc(text: str) -> str:
    return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("'", "\\'")


for rel, items in [("values/strings.xml", [(k, v) for k, v in EN]), ("values-ru/strings.xml", [(k, RU[k]) for k, _ in EN])]:
    p = R / rel
    t = p.read_text()
    assert "start_edit" not in t, rel
    idx = t.rindex("</resources>")
    block = "    <!-- 0.6: стартовая Limes — 3 экрана, редактируемая сетка (StartPageView) -->\n"
    for k, v in items:
        block += f'    <string name="{k}">{esc(v)}</string>\n'
    p.write_text(t[:idx] + block + t[idx:])
    print("strings added:", rel, len(items))
