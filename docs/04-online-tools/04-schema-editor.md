# The SQL schema editor

Design database tables as a list or a diagram, for SQLite, PostgreSQL, MySQL and MariaDB.

Open the side menu, show the screen options with **<** if needed, and tap the **SQL** icon. **Add table** starts a design. Tap a table or column to change it, and use **Diagram** to see how they are joined.

## Opening SQL scripts and SQLite databases

The **⋮** menu opens `.sql` scripts and SQLite databases in your project. From a script, only tables and their keys are read. **View as SQL** can save the result to a new `.sql` file.

## Servers and databases

Connect to a PostgreSQL, MySQL or MariaDB server, or open an SQLite database. Passwords are not saved. TLS can be **off**, **require** or **verify**; only **verify** checks the server's certificate. **Review changes** shows every statement before anything is applied. Back up your data first: MySQL and MariaDB cannot undo statements that already ran.

## What is not edited

Indexes, views, triggers and check rules are not shown in the editor.
