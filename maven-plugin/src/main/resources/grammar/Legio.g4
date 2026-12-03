grammar Legio;

document
    : NEWLINE* (statement NEWLINE+)* statement? EOF
    ;

statement
    : value (operator? value)*
    ;

value
    : ATOM
    | STRING
    | REFERENCE
    ;

operator
    : EQUAL
    | GREATER
    | SEMICOLON
    | AT
    ;

EQUAL       : '=';
GREATER     : '>';
SEMICOLON   : ';';
AT          : '@';
REFERENCE   : '[' ~[\]\r\n]+ ']';
STRING      : '"' ( '\\' . | ~["\\\r\n] )* '"';
ATOM        : ~[ \t\r\n=;>@"]+;
NEWLINE     : '\r'? '\n' [ \t]*;
HORIZONTAL  : [ \t]+ -> skip;
COMMENT     : '#' ~[\r\n]* -> skip;
