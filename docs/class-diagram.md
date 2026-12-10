# Class diagram (task 6.1)

```mermaid
classDiagram
    class Remote { <<interface>> }
    class GradeService { <<interface>>
        +submitMark(studentId, unitCode, mark)
        +submitMark(requestId, studentId, unitCode, mark)
        +getMark(studentId, unitCode) int
        +publishMarks(unitCode)
        +subscribe(studentId, listener)
        +subscribe(studentId, listener, leaseMillis) long
        +unsubscribe(studentId)
    }
    class StudentListener { <<interface>> +markPublished(unitCode) }
    Remote <|-- GradeService
    Remote <|-- StudentListener
    class Exception
    Exception <|-- GradeException
    GradeException <|-- InvalidMarkException
    GradeException <|-- UnknownStudentException
    GradeException <|-- MarkNotFoundException

    GradeService <|.. GradeServiceImpl
    GradeServiceImpl o-- MarkStore
    GradeServiceImpl o-- SubscriptionManager
    GradeServiceImpl o-- Notifier
    GradeServiceImpl o-- RequestCache
    Notifier ..> SubscriptionManager : removes dead leases
    SubscriptionManager o-- Lease
    Lease --> StudentListener : remote stub

    class RetryingProxy { timeout, retry, re-lookup, request id }
    RetryingProxy ..> GradeService : RMI stub
    LecturerClient --> RetryingProxy
    StudentClient --> RetryingProxy
    StudentClient ..|> StudentListener : exported callback
    ServerMain ..> GradeServiceImpl : export + bind
    RegistryMain ..> Registry
```

Serialisable classes: `String`, `int` (by value), the four exceptions (`Exception` is `Serializable`).
`StudentListener` is passed by remote reference (the client exports it; the server stores its stub).
