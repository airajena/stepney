// Loads the plugins once for all modules. Spotless shares a service between them and fails if each loads its own copy.

plugins {
    id("stepney.java-conventions") apply false
}
