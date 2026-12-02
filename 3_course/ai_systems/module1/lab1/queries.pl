% 1. phantom_assassin - герой?
hero(phantom_assassin).

% 2. Найти всех героев
hero(X).

% 3. Найти всех героев ловкости
has_attribute(X, agility).

% 4. Логическое И:
% найти agility-героев, которые являются carry
has_attribute(X, agility), has_role(X, carry).

% 5. Логическое ИЛИ:
% найти carry или mid
has_role(X, carry); has_role(X, mid).

% 6. Логическое НЕ:
% найти героев, для которых не указана роль carry
hero(X), \+ has_role(X, carry).

% 7. Запрос с использованием правила
agility_carry(X).

% 8. Более сложный вывод через правило
bkb_carry(X).
